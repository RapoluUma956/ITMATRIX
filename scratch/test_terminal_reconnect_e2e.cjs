function openTerminalSession(shell, testLabel) {
  return new Promise((resolve, reject) => {
    const url = `ws://localhost:8080/ws/terminal/admin?deviceId=1&serialNumber=PF5N8G2C&shell=${shell}`;
    const ws = new WebSocket(url);
    let sessionId = null;
    let accepted = false;
    let outputBuf = "";
    let commandSent = false;
    let commandVerified = false;
    let settled = false;

    const timer = setTimeout(() => {
      if (!settled) {
        settled = true;
        try { ws.close(); } catch {}
        reject(new Error(`[${testLabel}] Timeout waiting for command output. Accepted=${accepted}, Output=${JSON.stringify(outputBuf)}`));
      }
    }, 15000);

    ws.onmessage = (event) => {
      let msg;
      try {
        msg = JSON.parse(event.data);
      } catch {
        return;
      }

      if (msg.sessionId) sessionId = msg.sessionId;

      if (msg.messageType === "TERMINAL_ERROR") {
        if (!settled) {
          settled = true;
          clearTimeout(timer);
          try { ws.close(); } catch {}
          reject(new Error(`[${testLabel}] Received TERMINAL_ERROR: ${msg.payload}`));
        }
        return;
      }

      if (msg.messageType === "TERMINAL_CLOSED") {
        if (!settled) {
          settled = true;
          clearTimeout(timer);
          try { ws.close(); } catch {}
          reject(new Error(`[${testLabel}] Received unexpected TERMINAL_CLOSED on new session!`));
        }
        return;
      }

      if (msg.messageType === "SESSION_INITIALIZING") {
        // Simulate ResizeObserver firing early during initialization
        ws.send(JSON.stringify({
          messageType: "TERMINAL_RESIZE",
          sessionId,
          deviceId: 1,
          cols: 158,
          rows: 44,
          timestamp: Date.now()
        }));
      }

      if (msg.messageType === "TERMINAL_ACCEPTED" || msg.messageType === "TERMINAL_OPENED") {
        accepted = true;
        ws.send(JSON.stringify({
          messageType: "TERMINAL_RESIZE",
          sessionId,
          deviceId: 1,
          cols: 158,
          rows: 44,
          timestamp: Date.now()
        }));
      }

      if (msg.messageType === "TERMINAL_OUTPUT" && msg.payload) {
        outputBuf += msg.payload;

        if (accepted && !commandSent && (outputBuf.includes(">") || outputBuf.includes("PS "))) {
          commandSent = true;
          for (const ch of "whoami\r") {
            ws.send(JSON.stringify({
              messageType: "TERMINAL_INPUT",
              sessionId,
              deviceId: 1,
              payload: ch,
              timestamp: Date.now()
            }));
          }
        }

        if (commandSent && !commandVerified && outputBuf.toLowerCase().includes("sathwikakalvakuntla")) {
          commandVerified = true;
          settled = true;
          clearTimeout(timer);
          resolve({ ws, sessionId, outputBuf });
        }
      }
    };

    ws.onerror = (err) => {
      if (!settled) {
        settled = true;
        clearTimeout(timer);
        reject(new Error(`[${testLabel}] WebSocket error: ${err.message || err.type}`));
      }
    };
  });
}

function disconnectLikeFrontend(ws, sessionId) {
  ws.onopen = null;
  ws.onmessage = null;
  ws.onerror = null;
  ws.onclose = null;
  if (ws.readyState === WebSocket.OPEN) {
    ws.send(JSON.stringify({
      messageType: "TERMINAL_DISCONNECT",
      sessionId,
      deviceId: 1,
      timestamp: Date.now()
    }));
  }
  ws.close(1000, "Admin closed session");
}

async function runTests() {
  console.log("=== Testing Terminal Reconnect E2E (Immediate Disconnect + Reconnect) ===");

  // Step 1: Initial PowerShell connection
  const s1 = await openTerminalSession("powershell", "1-Initial-PowerShell");
  console.log(`[PASS] Initial PowerShell connected (sessionId=${s1.sessionId}) and executed 'whoami'`);

  // Step 2: Immediate Reconnect on PowerShell (0ms delay)
  disconnectLikeFrontend(s1.ws, s1.sessionId);
  const s2 = await openTerminalSession("powershell", "2-Reconnect-PowerShell");
  console.log(`[PASS] Reconnect #1 PowerShell connected (sessionId=${s2.sessionId}) and executed 'whoami'`);

  // Step 3: Immediate Reconnect #2 on PowerShell (0ms delay)
  disconnectLikeFrontend(s2.ws, s2.sessionId);
  const s3 = await openTerminalSession("powershell", "3-Reconnect-PowerShell-Again");
  console.log(`[PASS] Reconnect #2 PowerShell connected (sessionId=${s3.sessionId}) and executed 'whoami'`);

  // Step 4: Switch to CMD (0ms delay)
  disconnectLikeFrontend(s3.ws, s3.sessionId);
  const s4 = await openTerminalSession("cmd", "4-Switch-CMD");
  console.log(`[PASS] Switch to CMD connected (sessionId=${s4.sessionId}) and executed 'whoami'`);

  // Step 5: Reconnect CMD -> PowerShell (0ms delay)
  disconnectLikeFrontend(s4.ws, s4.sessionId);
  const s5 = await openTerminalSession("powershell", "5-Reconnect-CMD-to-PS");
  console.log(`[PASS] Reconnect CMD->PowerShell connected (sessionId=${s5.sessionId}) and executed 'whoami'`);

  disconnectLikeFrontend(s5.ws, s5.sessionId);
  console.log("\nALL TERMINAL RECONNECT E2E TESTS PASSED!");
  process.exit(0);
}

runTests().catch((err) => {
  console.error("\nTEST FAILED:", err.message);
  process.exit(1);
});
