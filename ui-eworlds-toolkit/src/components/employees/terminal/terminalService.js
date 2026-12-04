import { getAccessToken, getFreshAccessToken, getWsBaseUrl } from "../../../services/api";

export { getWsBaseUrl };

export function buildTerminalWsUrl({ deviceId, serialNumber, shell = "powershell", token }) {
  const wsBase = getWsBaseUrl();
  const effectiveToken = token || getAccessToken();

  const params = new URLSearchParams();
  if (effectiveToken) params.append("token", effectiveToken);
  if (deviceId) params.append("deviceId", String(deviceId));
  if (serialNumber) params.append("serialNumber", String(serialNumber));
  params.append("shell", shell);

  return `${wsBase}/ws/terminal/admin?${params.toString()}`;
}

export function createTerminalConnection({
  deviceId,
  serialNumber,
  shell = "powershell",
  onOutput,
  onStatusChange,
  onError,
}) {
  let ws = null;
  let isClosed = false;
  let currentSessionId = null;
  let pingInterval = null;

  function closeSocketSafely(socket, notifyDisconnect = true) {
    if (pingInterval) {
      clearInterval(pingInterval);
      pingInterval = null;
    }
    if (!socket) return;
    socket.onopen = null;
    socket.onmessage = null;
    socket.onerror = null;
    socket.onclose = null;

    if (notifyDisconnect && socket.readyState === WebSocket.OPEN) {
      try {
        socket.send(
          JSON.stringify({
            messageType: "TERMINAL_DISCONNECT",
            sessionId: currentSessionId,
            deviceId: deviceId,
            timestamp: Date.now(),
          })
        );
      } catch {}
    }

    try {
      if (socket.readyState === WebSocket.OPEN || socket.readyState === WebSocket.CONNECTING) {
        socket.close(1000, "Admin closed session");
      }
    } catch {}
  }

  let connectGen = 0;

  async function connect() {
    const gen = ++connectGen;
    if (ws) {
      closeSocketSafely(ws, true);
      ws = null;
    }

    currentSessionId = null;
    onStatusChange("connecting", "Connecting to employee monitoring agent...");

    try {
      const token = await getFreshAccessToken();
      if (isClosed || gen !== connectGen) return;
      if (!token) {
        onStatusChange("error", "Authentication session expired. Please sign in again.");
        if (onError) onError("Authentication session expired. Please sign in again.");
        return;
      }
      const url = buildTerminalWsUrl({ deviceId, serialNumber, shell, token });
      const socket = new WebSocket(url);
      ws = socket;

      socket.onopen = () => {
        if (ws !== socket || isClosed) return;
        onStatusChange("initializing", "Connected to relay. Initializing shell process on employee laptop...");
        pingInterval = setInterval(() => {
          if (ws === socket && socket.readyState === WebSocket.OPEN) {
            socket.send(JSON.stringify({ messageType: "PING", sessionId: currentSessionId, timestamp: Date.now() }));
          }
        }, 15000);
      };

      socket.onmessage = (event) => {
        if (ws !== socket || isClosed) return;
        try {
          const msg = JSON.parse(event.data);
          if (msg.sessionId) {
            currentSessionId = msg.sessionId;
          }

          switch (msg.messageType) {
            case "SESSION_INITIALIZING":
              onStatusChange("initializing", msg.payload || "Waiting for agent shell...");
              if (onOutput && msg.payload) {
                onOutput(`\r\n\x1b[36m[INFO] ${msg.payload}\x1b[0m\r\n`);
              }
              break;

            case "TERMINAL_ACCEPTED":
            case "TERMINAL_OPENED":
              onStatusChange("active", "Connected & Ready for Input");
              if (onOutput) {
                const banner = msg.payload || "Session established.\r\n";
                onOutput(`\x1b[32m[OK] Remote session authorized.\x1b[0m\r\n\r\n${banner}`);
              }
              break;

            case "TERMINAL_OUTPUT":
              if (onOutput && msg.payload) {
                onOutput(msg.payload);
              }
              break;

            case "TERMINAL_ERROR":
              onStatusChange("error", msg.payload || "Terminal error");
              if (onError) onError(msg.payload);
              if (onOutput && msg.payload) {
                onOutput(`\r\n\x1b[31m[ERROR] ${msg.payload}\x1b[0m\r\n`);
              }
              break;

            case "TERMINAL_CLOSED":
              onStatusChange("disconnected", "Session closed by agent");
              if (onOutput) {
                onOutput("\r\n\x1b[33m[Disconnected] Session ended.\x1b[0m\r\n");
              }
              break;

            case "PONG":
            case "HEARTBEAT_ACK":
              break;

            default:
              break;
          }
        } catch {
          // If raw text
          if (onOutput && event.data) {
            onOutput(event.data);
          }
        }
      };

      socket.onerror = () => {
        if (ws !== socket || isClosed) return;
        onStatusChange("error", "WebSocket communication error with relay");
        if (onError) onError("WebSocket connection error");
      };

      socket.onclose = (event) => {
        if (pingInterval) {
          clearInterval(pingInterval);
          pingInterval = null;
        }
        if (ws !== socket || isClosed) return;
        const reason =
          event.reason ||
          (event.code === 4004
            ? "Agent offline or not connected"
            : event.code === 1006
            ? "Unable to reach the terminal relay (Code: 1006). Ensure the backend service is deployed and running."
            : "Connection closed");
        if (event.code === 4004) {
          onStatusChange("error", "The employee laptop is offline or the monitoring agent is not running.");
          if (onError) onError("Monitoring agent offline or not connected to relay");
        } else {
          onStatusChange("disconnected", `Disconnected (Code: ${event.code})`);
        }
        if (onOutput) {
          onOutput(`\r\n\x1b[33m[Disconnected] Session closed (${reason})\x1b[0m\r\n`);
        }
      };
    } catch (err) {
      onStatusChange("error", err.message || "Failed to initialize WebSocket");
      if (onError) onError(err.message);
    }
  }

  function sendInput(text) {
    if (ws && ws.readyState === WebSocket.OPEN) {
      ws.send(
        JSON.stringify({
          messageType: "TERMINAL_INPUT",
          sessionId: currentSessionId,
          deviceId: deviceId,
          payload: text,
          timestamp: Date.now(),
        })
      );
    }
  }

  function sendResize(cols, rows) {
    if (ws && ws.readyState === WebSocket.OPEN) {
      ws.send(
        JSON.stringify({
          messageType: "TERMINAL_RESIZE",
          sessionId: currentSessionId,
          deviceId: deviceId,
          cols: cols,
          rows: rows,
          timestamp: Date.now(),
        })
      );
    }
  }

  function disconnect() {
    connectGen++;
    isClosed = true;
    const oldSocket = ws;
    ws = null;
    closeSocketSafely(oldSocket, true);
    currentSessionId = null;
  }

  connect();

  return {
    sendInput,
    sendResize,
    disconnect,
    reconnect: () => {
      disconnect();
      isClosed = false;
      connect();
    },
  };
}
