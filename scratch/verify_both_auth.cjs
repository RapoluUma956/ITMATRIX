async function login() {
  const res = await fetch("http://localhost:8080/api/v1/auth/login", {
    method: "POST",
    headers: { "Content-Type": "application/json" },
    body: JSON.stringify({ email: "admin@example.com", password: "Admin@123" }),
  });
  const json = await res.json();
  if (!res.ok || !json?.data?.accessToken) {
    throw new Error("Login failed: " + JSON.stringify(json));
  }
  return json.data.accessToken;
}

async function testRemoteDesktopConsent(token) {
  return new Promise((resolve, reject) => {
    const url = `ws://localhost:8080/ws/remote-desktop/admin?token=${encodeURIComponent(token)}&deviceId=1&serialNumber=PF5N8G2C`;
    const ws = new WebSocket(url);
    let requestPending = false;
    let consentDisplayed = false;

    const timer = setTimeout(() => {
      ws.close();
      reject(new Error(`Timeout waiting for CONSENT_DISPLAYED (requestPending=${requestPending}, consentDisplayed=${consentDisplayed})`));
    }, 15000);

    ws.onmessage = (e) => {
      const msg = JSON.parse(e.data);
      console.log("[RD-Test] msg:", msg.messageType, msg.payload || "");
      if (msg.messageType === "REQUEST_PENDING") requestPending = true;
      if (msg.messageType === "CONSENT_DISPLAYED") {
        consentDisplayed = true;
        clearTimeout(timer);
        // Disconnect cleanly after 2 seconds so employee sees/confirms cancellation too
        setTimeout(() => {
          ws.send(JSON.stringify({ messageType: "DISCONNECT", sessionId: msg.sessionId, timestamp: Date.now() }));
          ws.close(1000, "Test complete");
          resolve({ requestPending, consentDisplayed, sessionId: msg.sessionId });
        }, 1500);
      }
      if (msg.messageType === "ERROR" || msg.messageType === "FAILED") {
        clearTimeout(timer);
        ws.close();
        reject(new Error("RD error: " + msg.payload));
      }
    };

    ws.onerror = (err) => {
      clearTimeout(timer);
      reject(new Error("RD WS error: " + (err.message || err.type)));
    };
  });
}

async function testTerminal(token) {
  return new Promise((resolve, reject) => {
    const url = `ws://localhost:8080/ws/terminal/admin?token=${encodeURIComponent(token)}&deviceId=1&serialNumber=PF5N8G2C&shell=powershell`;
    const ws = new WebSocket(url);
    let sessionId = null;
    let accepted = false;
    let out = "";
    let sent = false;

    const timer = setTimeout(() => {
      ws.close();
      reject(new Error("Terminal test timeout. out=" + JSON.stringify(out)));
    }, 15000);

    ws.onmessage = (e) => {
      const msg = JSON.parse(e.data);
      if (msg.sessionId) sessionId = msg.sessionId;
      if (msg.messageType === "TERMINAL_ACCEPTED") accepted = true;
      if (msg.messageType === "TERMINAL_ERROR") {
        clearTimeout(timer);
        ws.close();
        reject(new Error("Terminal error: " + msg.payload));
      }
      if (msg.messageType === "TERMINAL_OUTPUT" && msg.payload) {
        out += msg.payload;
        if (accepted && !sent && out.includes("PS ")) {
          sent = true;
          const cmd = "Write-Output \"HOOK=$($null -ne $ExecutionContext.InvokeCommand.PostCommandLookupAction);HOST=$env:COMPUTERNAME\"\r";
          ws.send(JSON.stringify({ messageType: "TERMINAL_INPUT", sessionId, deviceId: 1, payload: cmd, timestamp: Date.now() }));
        }
        if (sent && out.includes("HOOK=True")) {
          clearTimeout(timer);
          ws.send(JSON.stringify({ messageType: "TERMINAL_DISCONNECT", sessionId, deviceId: 1, timestamp: Date.now() }));
          ws.close(1000, "Test complete");
          resolve(out);
        }
      }
    };
  });
}

(async () => {
  const token = await login();
  console.log("Logged in cleanly.");
  const rd = await testRemoteDesktopConsent(token);
  console.log("Remote Desktop Consent Test PASSED:", rd);
  const term = await testTerminal(token);
  console.log("Terminal Test PASSED (hook active + runs on employee host).");
  process.exit(0);
})().catch((e) => {
  console.error("VERIFICATION FAILED:", e);
  process.exit(1);
});
