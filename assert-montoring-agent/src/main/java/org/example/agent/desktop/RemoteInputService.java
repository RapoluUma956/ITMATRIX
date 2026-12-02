package org.example.agent.desktop;

import java.awt.*;
import java.awt.datatransfer.StringSelection;
import java.awt.event.InputEvent;
import java.awt.event.KeyEvent;
import java.io.File;
import java.io.FileOutputStream;
import java.util.Base64;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Supplier;

/**
 * Executes remote input actions (mouse, keyboard, clipboard, file transfer) on the employee machine using
 * Java Robot.
 *
 * <p>The instance is created per remote session and {@link #close()}d when it ends: any key or mouse button
 * the admin was holding is released and partially received files are discarded, so ending (or revoking) a
 * session can never leave a modifier key stuck down on the employee's computer.
 */
public class RemoteInputService {

    private static final long MAX_TRANSFER_BYTES = 100L * 1024 * 1024;

    private final Robot robot;
    /** Desktop rectangle that the normalised (0..1) coordinates sent by the admin map onto. */
    private final Supplier<Rectangle> desktopBounds;

    private final Set<Integer> pressedKeys = ConcurrentHashMap.newKeySet();
    private final Set<Integer> pressedButtons = ConcurrentHashMap.newKeySet();

    private final Map<String, FileOutputStream> openFiles = new ConcurrentHashMap<>();
    private final Map<String, File> openFilePaths = new ConcurrentHashMap<>();
    private final Map<String, Long> openFileBytes = new ConcurrentHashMap<>();

    public RemoteInputService(Supplier<Rectangle> desktopBounds) throws AWTException {
        if (GraphicsEnvironment.isHeadless()) {
            throw new AWTException("GraphicsEnvironment is headless; cannot simulate inputs.");
        }
        this.robot = new Robot();
        this.desktopBounds = desktopBounds;
    }

    public void handleInput(String inputType, Double normX, Double normY, Integer button, Integer deltaY, Integer keyCode, String key) {
        if (inputType == null) return;

        try {
            switch (inputType.toUpperCase()) {
                case "MOUSE_MOVE":
                    moveTo(normX, normY);
                    break;

                case "MOUSE_DOWN": {
                    moveTo(normX, normY);
                    int mask = getButtonMask(button);
                    robot.mousePress(mask);
                    pressedButtons.add(mask);
                    break;
                }

                case "MOUSE_UP": {
                    moveTo(normX, normY);
                    int mask = getButtonMask(button);
                    robot.mouseRelease(mask);
                    pressedButtons.remove(mask);
                    break;
                }

                case "CLICK": {
                    moveTo(normX, normY);
                    int mask = getButtonMask(button);
                    robot.mousePress(mask);
                    robot.delay(15);
                    robot.mouseRelease(mask);
                    break;
                }

                case "DOUBLE_CLICK": {
                    moveTo(normX, normY);
                    int mask = getButtonMask(button);
                    robot.mousePress(mask);
                    robot.delay(15);
                    robot.mouseRelease(mask);
                    robot.delay(50);
                    robot.mousePress(mask);
                    robot.delay(15);
                    robot.mouseRelease(mask);
                    break;
                }

                case "SCROLL":
                    moveTo(normX, normY);
                    if (deltaY != null && deltaY != 0) {
                        robot.mouseWheel(deltaY > 0 ? 1 : -1);
                    }
                    break;

                case "KEY_DOWN":
                    if (keyCode != null && keyCode > 0) {
                        int awtKey = mapToAwtKey(keyCode);
                        if (awtKey != KeyEvent.VK_UNDEFINED) {
                            robot.keyPress(awtKey);
                            pressedKeys.add(awtKey);
                        }
                    }
                    break;

                case "KEY_UP":
                    if (keyCode != null && keyCode > 0) {
                        int awtKey = mapToAwtKey(keyCode);
                        if (awtKey != KeyEvent.VK_UNDEFINED) {
                            robot.keyRelease(awtKey);
                            pressedKeys.remove(awtKey);
                        }
                    }
                    break;

                default:
                    break;
            }
        } catch (Exception e) {
            System.err.println("[RemoteInput] Error executing input action '" + inputType + "': " + e.getMessage());
        }
    }

    private void moveTo(Double normX, Double normY) {
        if (normX == null || normY == null) return;
        Rectangle b = desktopBounds.get();
        double nx = Math.max(0.0, Math.min(1.0, normX));
        double ny = Math.max(0.0, Math.min(1.0, normY));
        int x = b.x + (int) Math.round(nx * (b.width - 1));
        int y = b.y + (int) Math.round(ny * (b.height - 1));
        robot.mouseMove(x, y);
    }

    public void setClipboardText(String text) {
        if (text == null) return;
        try {
            StringSelection selection = new StringSelection(text);
            Toolkit.getDefaultToolkit().getSystemClipboard().setContents(selection, null);
            System.out.println("[RemoteInput] Clipboard synchronized from admin (" + text.length() + " chars).");
        } catch (Exception e) {
            System.err.println("[RemoteInput] Failed to set clipboard: " + e.getMessage());
        }
    }

    public void handleFileTransferMeta(String fileName, Long fileSize) {
        if (fileName == null || fileName.isBlank()) return;
        try {
            if (fileSize != null && fileSize > MAX_TRANSFER_BYTES) {
                System.err.println("[RemoteInput] Rejected file transfer '" + fileName + "': " + fileSize
                        + " bytes exceeds the " + MAX_TRANSFER_BYTES + " byte limit.");
                return;
            }
            File targetFolder = new File(new File(System.getProperty("user.home"), "Downloads"), "AssetManagement_Transfers");
            if (!targetFolder.exists()) {
                targetFolder.mkdirs();
            }
            // Strip any path components sent by the remote side
            String safeName = new File(fileName).getName().replaceAll("[\\\\/:*?\"<>|\\p{Cntrl}]", "_");
            if (safeName.isBlank()) safeName = "transfer.bin";
            File outFile = new File(targetFolder, safeName);
            int n = 1;
            while (outFile.exists()) { // never overwrite an existing employee file
                int dot = safeName.lastIndexOf('.');
                String base = dot > 0 ? safeName.substring(0, dot) : safeName;
                String ext = dot > 0 ? safeName.substring(dot) : "";
                outFile = new File(targetFolder, base + " (" + n++ + ")" + ext);
            }
            openFiles.put(fileName, new FileOutputStream(outFile));
            openFilePaths.put(fileName, outFile);
            openFileBytes.put(fileName, 0L);
            System.out.println("[RemoteInput] Receiving file transfer: " + outFile.getAbsolutePath() + " (" + fileSize + " bytes)");
        } catch (Exception e) {
            System.err.println("[RemoteInput] Failed to start file receive: " + e.getMessage());
        }
    }

    public void handleFileTransferChunk(String fileName, String base64Data, boolean isLast) {
        FileOutputStream fos = openFiles.get(fileName);
        if (fos == null) return;
        try {
            byte[] bytes = Base64.getDecoder().decode(base64Data);
            long total = openFileBytes.merge(fileName, (long) bytes.length, Long::sum);
            if (total > MAX_TRANSFER_BYTES) {
                System.err.println("[RemoteInput] File transfer '" + fileName + "' exceeded size limit; discarding.");
                discardTransfer(fileName);
                return;
            }
            fos.write(bytes);
            if (isLast) {
                fos.flush();
                fos.close();
                openFiles.remove(fileName);
                openFileBytes.remove(fileName);
                File done = openFilePaths.remove(fileName);
                System.out.println("[RemoteInput] Completed file transfer: " + (done != null ? done.getAbsolutePath() : fileName));
            }
        } catch (Exception e) {
            System.err.println("[RemoteInput] Failed to write file chunk: " + e.getMessage());
            discardTransfer(fileName);
        }
    }

    private void discardTransfer(String fileName) {
        FileOutputStream fos = openFiles.remove(fileName);
        File f = openFilePaths.remove(fileName);
        openFileBytes.remove(fileName);
        try { if (fos != null) fos.close(); } catch (Exception ignored) { }
        if (f != null) { //noinspection ResultOfMethodCallIgnored
            f.delete();
        }
    }

    /** Releases everything the remote side was holding and discards unfinished transfers. */
    public void close() {
        try {
            for (Integer key : pressedKeys) {
                robot.keyRelease(key);
            }
            for (Integer mask : pressedButtons) {
                robot.mouseRelease(mask);
            }
        } catch (Exception ignored) {
        }
        pressedKeys.clear();
        pressedButtons.clear();
        for (String name : openFiles.keySet().toArray(new String[0])) {
            discardTransfer(name);
        }
    }

    private int getButtonMask(Integer button) {
        if (button == null) return InputEvent.BUTTON1_DOWN_MASK;
        return switch (button) {
            case 1 -> InputEvent.BUTTON2_DOWN_MASK; // middle
            case 2 -> InputEvent.BUTTON3_DOWN_MASK; // right
            default -> InputEvent.BUTTON1_DOWN_MASK; // left
        };
    }

    private int mapToAwtKey(int jsKeyCode) {
        return switch (jsKeyCode) {
            case 8 -> KeyEvent.VK_BACK_SPACE;
            case 9 -> KeyEvent.VK_TAB;
            case 13 -> KeyEvent.VK_ENTER;
            case 16 -> KeyEvent.VK_SHIFT;
            case 17 -> KeyEvent.VK_CONTROL;
            case 18 -> KeyEvent.VK_ALT;
            case 19 -> KeyEvent.VK_PAUSE;
            case 20 -> KeyEvent.VK_CAPS_LOCK;
            case 27 -> KeyEvent.VK_ESCAPE;
            case 32 -> KeyEvent.VK_SPACE;
            case 33 -> KeyEvent.VK_PAGE_UP;
            case 34 -> KeyEvent.VK_PAGE_DOWN;
            case 35 -> KeyEvent.VK_END;
            case 36 -> KeyEvent.VK_HOME;
            case 37 -> KeyEvent.VK_LEFT;
            case 38 -> KeyEvent.VK_UP;
            case 39 -> KeyEvent.VK_RIGHT;
            case 40 -> KeyEvent.VK_DOWN;
            case 44 -> KeyEvent.VK_PRINTSCREEN;
            case 45 -> KeyEvent.VK_INSERT;
            case 46 -> KeyEvent.VK_DELETE;
            case 91, 92 -> KeyEvent.VK_WINDOWS;
            case 93 -> KeyEvent.VK_CONTEXT_MENU;
            case 106 -> KeyEvent.VK_MULTIPLY;
            case 107 -> KeyEvent.VK_ADD;
            case 109 -> KeyEvent.VK_SUBTRACT;
            case 110 -> KeyEvent.VK_DECIMAL;
            case 111 -> KeyEvent.VK_DIVIDE;
            case 144 -> KeyEvent.VK_NUM_LOCK;
            case 145 -> KeyEvent.VK_SCROLL_LOCK;
            case 186 -> KeyEvent.VK_SEMICOLON;
            case 187 -> KeyEvent.VK_EQUALS;
            case 188 -> KeyEvent.VK_COMMA;
            case 189 -> KeyEvent.VK_MINUS;
            case 190 -> KeyEvent.VK_PERIOD;
            case 191 -> KeyEvent.VK_SLASH;
            case 192 -> KeyEvent.VK_BACK_QUOTE;
            case 219 -> KeyEvent.VK_OPEN_BRACKET;
            case 220 -> KeyEvent.VK_BACK_SLASH;
            case 221 -> KeyEvent.VK_CLOSE_BRACKET;
            case 222 -> KeyEvent.VK_QUOTE;
            default -> {
                if (jsKeyCode >= 65 && jsKeyCode <= 90) { // A-Z
                    yield jsKeyCode;
                }
                if (jsKeyCode >= 48 && jsKeyCode <= 57) { // 0-9
                    yield jsKeyCode;
                }
                if (jsKeyCode >= 96 && jsKeyCode <= 105) { // numpad 0-9
                    yield KeyEvent.VK_NUMPAD0 + (jsKeyCode - 96);
                }
                if (jsKeyCode >= 112 && jsKeyCode <= 123) { // F1-F12
                    yield KeyEvent.VK_F1 + (jsKeyCode - 112);
                }
                yield KeyEvent.VK_UNDEFINED;
            }
        };
    }
}
