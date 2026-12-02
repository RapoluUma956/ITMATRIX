async function testRemoteDesktopFlow() {
  return new Promise((resolve, reject) => {
    console.log("=== Testing Remote Desktop WebSocket Flow with Consent Signaling ===");
    const url = "ws://localhost:8080/ws/remote-desktop/admin?deviceId=1&serialNumber=PF5N8G2C";
    console.log("Connecting to:", url);
    const ws = new WebSocket(url);

    let consentDisplayed = false;
    let approved = false;

    ws.onopen = () => {
      console.log("[Test-Admin] Connected to /ws/remote-desktop/admin relay!");
    };

    ws.onmessage = (event) => {
      const data = event.data;
      if (typeof data !== "string") {
        const size = data.size || data.byteLength || 0;
        console.log(`[Test-Admin] >>> SUCCESS! Received binary JPEG screen frame! Size: ${size} bytes!`);
        ws.close();
        resolve({ status: "STREAMING_SUCCESS", frameSize: size });
        return;
      }

      try {
        const msg = JSON.parse(data);
        console.log(`[Test-Admin] Received message: type=${msg.messageType}, sessionId=${msg.sessionId}, payload="${msg.payload}"`);

        if (msg.messageType === "REQUEST_PENDING") {
          console.log("[Test-Admin] Relay confirmed: Request sent to employee agent.");
        }

        if (msg.messageType === "CONSENT_DISPLAYED") {
          consentDisplayed = true;
          console.log("\n>>> [VERIFIED] CONSENT DIALOG IS NOW DISPLAYED ON EMPLOYEE WINDOWS DESKTOP! <<<");
          console.log(">>> Please look at your screen to see the popup dialog! <<<\n");
        }

        if (msg.messageType === "APPROVED") {
          approved = true;
          console.log(`[Test-Admin] >>> EMPLOYEE APPROVED ACCESS! Screen resolution: ${msg.screenWidth}x${msg.screenHeight}`);
        }

        if (msg.messageType === "REJECTED") {
          console.log("[Test-Admin] >>> EMPLOYEE REJECTED ACCESS or dialog timed out.");
          ws.close();
          resolve({ status: "REJECTED_CLEANLY", consentDisplayed });
        }

        if (msg.messageType === "DISCONNECTED") {
          console.log("[Test-Admin] Session disconnected:", msg.payload);
        }
      } catch (e) {
        console.log("[Test-Admin] Raw message:", data);
      }
    };

    ws.onerror = (err) => {
      console.error("[Test-Admin] WebSocket Error:", err.message || err);
      reject(err);
    };

    ws.onclose = (event) => {
      console.log("[Test-Admin] Connection closed. Code:", event.code, "Reason:", event.reason);
    };

    // 45-second test timeout
    setTimeout(() => {
      console.log("[Test-Admin] Test finished after 40 seconds.");
      ws.close();
      resolve({ status: "TIMEOUT", consentDisplayed, approved });
    }, 40000);
  });
}

testRemoteDesktopFlow().then(res => {
  console.log("\n================ TEST SUMMARY ================");
  console.log("Result:", JSON.stringify(res, null, 2));
  console.log("==============================================\n");
  process.exit(0);
});
