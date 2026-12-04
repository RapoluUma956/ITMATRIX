import { getAccessToken, getFreshAccessToken, getWsBaseUrl } from "../../../services/api";

export { getWsBaseUrl };

export function buildRemoteDesktopWsUrl({ deviceId, serialNumber, token }) {
  const wsBase = getWsBaseUrl();
  const effectiveToken = token || getAccessToken();

  const params = new URLSearchParams();
  if (effectiveToken) params.append("token", effectiveToken);
  if (deviceId) params.append("deviceId", String(deviceId));
  if (serialNumber) params.append("serialNumber", String(serialNumber));

  return `${wsBase}/ws/remote-desktop/admin?${params.toString()}`;
}

export function createRemoteDesktopConnection({
  deviceId,
  serialNumber,
  onFrame,
  onStatusChange,
  onError,
  onResolution,
  onClipboard,
  onFileProgress,
  onWarning,
}) {
  let ws = null;
  let isClosed = false;
  let currentSessionId = null;
  let pingInterval = null;
  let finished = false; // a terminal state (denied, expired, ended...) was reached; later socket events must not overwrite it
  let connectGen = 0;

  function finish(status, message) {
    finished = true;
    onStatusChange(status, message);
  }

  async function connect() {
    const gen = ++connectGen;
    onStatusChange("connecting", "Connecting to employee monitoring agent...");

    try {
      const token = await getFreshAccessToken();
      if (isClosed || gen !== connectGen) return;
      if (!token) {
        finish("error", "Authentication session expired. Please sign in again.");
        if (onError) onError("Authentication session expired. Please sign in again.");
        return;
      }
      const url = buildRemoteDesktopWsUrl({ deviceId, serialNumber, token });
      ws = new WebSocket(url);
      ws.binaryType = "blob"; // JPEG screen frames arrive as binary Blobs
      const thisWs = ws;

      ws.onopen = () => {
        onStatusChange("connected", "Connected to remote desktop relay");
        // Start keepalive ping every 15s
        pingInterval = setInterval(() => {
          if (ws && ws.readyState === WebSocket.OPEN) {
            ws.send(JSON.stringify({ messageType: "PING", timestamp: Date.now() }));
          }
        }, 15000);
      };

      ws.onmessage = async (event) => {
        // 1. Binary Frame handling (High Performance Screen Stream)
        if (thisWs !== ws) return;
        if (event.data instanceof Blob) {
          try {
            const bitmap = await createImageBitmap(event.data);
            if (onFrame) {
              onFrame(bitmap);
            }
          } catch (err) {
            console.error("[RemoteDesktop] Error decoding frame bitmap:", err);
          }
          return;
        }

        // 2. JSON Control Messages
        try {
          const msg = JSON.parse(event.data);
          if (msg.sessionId) {
            currentSessionId = msg.sessionId;
          }

          switch (msg.messageType) {
            case "CONSENT_DISPLAYED":
              onStatusChange(
                "awaiting_consent",
                msg.payload || "Consent prompt is displayed on employee desktop. Waiting for approval..."
              );
              break;

            case "REQUEST_PENDING":
            case "PENDING_APPROVAL":
              onStatusChange(
                "request_pending",
                msg.payload || "Remote access request sent. Awaiting employee consent..."
              );
              break;

            case "APPROVED":
              onStatusChange("active", "Employee granted access. Streaming remote screen...");
              if (onResolution && msg.screenWidth && msg.screenHeight) {
                onResolution(msg.screenWidth, msg.screenHeight);
              }
              break;

            case "DENIED":
            case "REJECTED":
              finish("denied", msg.payload || "Employee denied remote access request.");
              break;

            case "EXPIRED":
              finish("expired", msg.payload || "Consent request expired after 60s without employee response.");
              break;

            case "CANCELLED":
              finish("cancelled", msg.payload || "Remote access session was cancelled.");
              break;

            case "FAILED":
              if (onError) onError(msg.payload || "Remote access session failed.");
              finish("error", msg.payload || "Remote access session failed.");
              break;

            case "RESOLUTION":
              if (onResolution && msg.screenWidth && msg.screenHeight) {
                onResolution(msg.screenWidth, msg.screenHeight);
              }
              break;

            case "CLIPBOARD":
              if (onClipboard && msg.payload) {
                onClipboard(msg.payload);
              }
              break;

            case "FILE_TRANSFER_PROGRESS":
              if (onFileProgress) {
                onFileProgress(msg);
              }
              break;

            case "DISCONNECTED":
              finish("disconnected", msg.payload || "Remote session ended.");
              break;

            case "ERROR":
              if (onError) onError(msg.payload || "Remote desktop relay error");
              finish("error", msg.payload || "Connection error");
              break;

            case "STREAM_WARNING":
              if (onWarning) onWarning(msg.payload || "Screen capture problem on the employee computer");
              break;

            case "PONG":
              break;

            default:
              break;
          }
        } catch (parseErr) {
          console.warn("[RemoteDesktop] Non-JSON text message received:", event.data);
        }
      };

      ws.onerror = () => {
        if (!isClosed && !finished && thisWs === ws) {
          onError("Could not reach the remote desktop relay. Please check the server connection.");
        }
      };

      ws.onclose = (event) => {
        if (pingInterval) clearInterval(pingInterval);
        // A denial / expiry / error message already told the user why; do not replace it with a generic close.
        if (!isClosed && !finished && thisWs === ws) {
          const reason = event.reason || (event.code === 1000 ? "Session closed" : `Connection closed (Code: ${event.code})`);
          finish(event.code >= 4000 ? "error" : "disconnected", reason);
        }
      };
    } catch (err) {
      onError(err.message || "Failed to establish remote desktop connection");
      onStatusChange("error", err.message);
    }
  }

  function sendInput(inputObj) {
    if (ws && ws.readyState === WebSocket.OPEN) {
      ws.send(
        JSON.stringify({
          messageType: "INPUT",
          sessionId: currentSessionId,
          ...inputObj,
          timestamp: Date.now(),
        })
      );
    }
  }

  function sendClipboard(text) {
    if (ws && ws.readyState === WebSocket.OPEN) {
      ws.send(
        JSON.stringify({
          messageType: "CLIPBOARD",
          sessionId: currentSessionId,
          payload: text,
          timestamp: Date.now(),
        })
      );
    }
  }

  async function sendFile(file, onProgress) {
    if (!ws || ws.readyState !== WebSocket.OPEN) return;

    const CHUNK_SIZE = 64 * 1024; // 64KB chunks
    const totalChunks = Math.ceil(file.size / CHUNK_SIZE);

    // Send metadata first
    ws.send(
      JSON.stringify({
        messageType: "FILE_TRANSFER_META",
        sessionId: currentSessionId,
        fileName: file.name,
        fileSize: file.size,
        totalChunks,
        timestamp: Date.now(),
      })
    );

    // Read and send chunks
    for (let i = 0; i < totalChunks; i++) {
      if (ws.readyState !== WebSocket.OPEN) break;
      const start = i * CHUNK_SIZE;
      const end = Math.min(start + CHUNK_SIZE, file.size);
      const slice = file.slice(start, end);
      const buffer = await slice.arrayBuffer();
      const base64Data = btoa(
        new Uint8Array(buffer).reduce((data, byte) => data + String.fromCharCode(byte), "")
      );

      ws.send(
        JSON.stringify({
          messageType: "FILE_TRANSFER_CHUNK",
          sessionId: currentSessionId,
          fileName: file.name,
          chunkIndex: i,
          totalChunks,
          payload: base64Data,
          timestamp: Date.now(),
        })
      );

      if (onProgress) {
        onProgress(Math.round(((i + 1) / totalChunks) * 100));
      }
    }
  }

  function disconnect() {
    isClosed = true;
    connectGen++;
    if (pingInterval) clearInterval(pingInterval);
    if (ws) {
      try {
        if (ws.readyState === WebSocket.OPEN) {
          ws.send(
            JSON.stringify({
              messageType: "DISCONNECT",
              sessionId: currentSessionId,
              timestamp: Date.now(),
            })
          );
        }
        ws.close(1000, "Admin closed session");
      } catch (ignored) {}
      ws = null;
    }
  }

  connect();

  return {
    sendInput,
    sendClipboard,
    sendFile,
    disconnect,
    getSessionId: () => currentSessionId,
  };
}
