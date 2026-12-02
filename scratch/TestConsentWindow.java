import org.example.agent.util.WindowsSession;
import java.nio.file.*;
import java.io.*;

public class TestConsentWindow {
    public static void main(String[] args) throws Exception {
        ProcessBuilder pb = new ProcessBuilder("powershell.exe", "-NoProfile", "-STA", "-ExecutionPolicy", "Bypass",
                "-File", "assert-montoring-agent\\src\\main\\resources\\consent-dialog.ps1");
        pb.environment().put("ITM_ADMIN_NAME", "Admin User");
        pb.environment().put("ITM_ADMIN_EMAIL", "admin@example.com");
        pb.environment().put("ITM_DEVICE_NAME", "INNTPAD-5N8G2C");
        pb.environment().put("ITM_TIMEOUT", "4");
        pb.redirectErrorStream(true);
        Process p = pb.start();
        Thread.sleep(2000);
        System.out.println("Process alive=" + p.isAlive() + " pid=" + p.pid());
        for (WindowsSession.WindowInfo w : WindowsSession.listUserWindows()) {
            if (w.pid() == p.pid() || w.title().contains("Consent") || w.title().contains("Remote")) {
                System.out.println("FOUND WINDOW: hwnd=" + w.hwnd() + " pid=" + w.pid() + " title=" + w.title());
            }
        }
        System.out.println("All visible windows count=" + WindowsSession.listUserWindows().size());
        p.waitFor();
        System.out.println("Exit=" + p.exitValue());
    }
}
