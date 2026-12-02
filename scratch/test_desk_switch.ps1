Add-Type -TypeDefinition @'
using System;
using System.Runtime.InteropServices;
public class TestDeskSwitch {
    [DllImport("user32.dll", CharSet = CharSet.Unicode, SetLastError = true)]
    public static extern IntPtr OpenDesktopW(string lpszDesktop, uint dwFlags, bool fInherit, uint dwDesiredAccess);
    [DllImport("user32.dll", SetLastError = true)]
    public static extern bool CloseDesktop(IntPtr hDesktop);
    public static void Check() {
        IntPtr h = OpenDesktopW("Default", 0, false, 0x0100 | 0x0080 | 0x0002); // DESKTOP_SWITCHDESKTOP | DESKTOP_WRITEOBJECTS | DESKTOP_CREATEWINDOW
        Console.WriteLine("OpenDesktop(Default)=" + h + " err=" + Marshal.GetLastWin32Error());
        if (h != IntPtr.Zero) CloseDesktop(h);
    }
}
'@
[TestDeskSwitch]::Check()
