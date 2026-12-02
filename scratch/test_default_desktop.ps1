Add-Type -TypeDefinition @'
using System;
using System.Runtime.InteropServices;

public class DefaultLauncher {
    [StructLayout(LayoutKind.Sequential, CharSet = CharSet.Unicode)]
    public struct STARTUPINFOW {
        public int cb;
        public string lpReserved;
        public string lpDesktop;
        public string lpTitle;
        public int dwX, dwY, dwXSize, dwYSize, dwXCountChars, dwYCountChars, dwFillAttribute, dwFlags;
        public short wShowWindow, cbReserved2;
        public IntPtr lpReserved2, hStdInput, hStdOutput, hStdError;
    }

    [StructLayout(LayoutKind.Sequential)]
    public struct PROCESS_INFORMATION {
        public IntPtr hProcess, hThread;
        public int dwProcessId, dwThreadId;
    }

    [DllImport("kernel32.dll", CharSet = CharSet.Unicode, SetLastError = true)]
    public static extern bool CreateProcessW(
        string lpApplicationName, string lpCommandLine, IntPtr lpProcessAttributes,
        IntPtr lpThreadAttributes, bool bInheritHandles, uint dwCreationFlags,
        IntPtr lpEnvironment, string lpCurrentDirectory, ref STARTUPINFOW lpStartupInfo,
        out PROCESS_INFORMATION lpProcessInformation);

    [DllImport("kernel32.dll", SetLastError = true)]
    public static extern uint WaitForSingleObject(IntPtr hHandle, uint dwMilliseconds);

    [DllImport("kernel32.dll", SetLastError = true)]
    public static extern bool CloseHandle(IntPtr hObject);

    public static int LaunchOnDefault(string cmdLine, string workDir) {
        var si = new STARTUPINFOW();
        si.cb = Marshal.SizeOf(si);
        si.lpDesktop = "WinSta0\\Default";
        PROCESS_INFORMATION pi;
        uint CREATE_NO_WINDOW = 0x08000000;
        bool ok = CreateProcessW(null, cmdLine, IntPtr.Zero, IntPtr.Zero, false, CREATE_NO_WINDOW, IntPtr.Zero, workDir, ref si, out pi);
        if (!ok) {
            Console.WriteLine("CreateProcessW failed: " + Marshal.GetLastWin32Error());
            return -1;
        }
        Console.WriteLine("Launched PID=" + pi.dwProcessId + " on WinSta0\\Default");
        WaitForSingleObject(pi.hProcess, 10000);
        CloseHandle(pi.hThread);
        CloseHandle(pi.hProcess);
        return pi.dwProcessId;
    }
}
'@

$outFile = "$env:TEMP\default_desk_probe.txt"
Remove-Item $outFile -Force -ErrorAction SilentlyContinue
$cmd = "powershell.exe -NoProfile -ExecutionPolicy Bypass -Command `"& { `$p = Get-Process | Where-Object { `$_.MainWindowTitle } | Select-Object -First 8 ProcessName, MainWindowTitle; `$p | Out-File '$outFile' -Encoding utf8 }`""
[DefaultLauncher]::LaunchOnDefault($cmd, (Get-Location).Path) | Out-Null
if (Test-Path $outFile) {
    Get-Content $outFile
} else {
    Write-Output "No output file created"
}
