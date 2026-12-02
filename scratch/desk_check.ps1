Add-Type -TypeDefinition @'
using System;
using System.Runtime.InteropServices;
using System.Text;
public class DeskCheck {
    [DllImport("user32.dll")] public static extern IntPtr GetProcessWindowStation();
    [DllImport("user32.dll")] public static extern IntPtr GetThreadDesktop(int dwThreadId);
    [DllImport("kernel32.dll")] public static extern int GetCurrentThreadId();
    [DllImport("user32.dll", CharSet = CharSet.Unicode)]
    public static extern bool GetUserObjectInformationW(IntPtr hObj, int nIndex, StringBuilder pvInfo, int nLength, out int lpnLengthNeeded);
    public static string Name(IntPtr h) {
        var sb = new StringBuilder(256);
        int need;
        if (GetUserObjectInformationW(h, 2, sb, sb.Capacity * 2, out need)) return sb.ToString();
        return "err=" + Marshal.GetLastWin32Error();
    }
}
'@
Write-Output ("WinSta=" + [DeskCheck]::Name([DeskCheck]::GetProcessWindowStation()))
Write-Output ("Desktop=" + [DeskCheck]::Name([DeskCheck]::GetThreadDesktop([DeskCheck]::GetCurrentThreadId())))
