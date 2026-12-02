# ITMATRIX remote terminal bootstrap (runs once when the PowerShell session starts).
#
# Why this exists: the agent talks to PowerShell through pipes. When PowerShell's stdout is redirected it
# *waits* for every native program to exit and captures its output - including GUI programs. So typing
# "notepad.exe" or "mspaint.exe" opened the window but froze the terminal until the employee closed it, and
# no later command ran. This hook launches GUI executables through Start-Process (ShellExecute) instead, which
# returns immediately and starts the program in the employee's interactive desktop session.
#
# Only GUI programs typed by the admin are affected. Console programs (ipconfig, ping, git ...), cmdlets,
# scripts and pipelines behave exactly as before. If anything in this file fails the shell still works.

try {
    Add-Type -TypeDefinition @'
using System;
using System.IO;
public static class ItmPe {
    // 2 = Windows GUI, 3 = Windows console, 0 = unknown / not a PE file
    public static int Subsystem(string path) {
        try {
            using (FileStream fs = new FileStream(path, FileMode.Open, FileAccess.Read, FileShare.ReadWrite | FileShare.Delete)) {
                BinaryReader br = new BinaryReader(fs);
                if (fs.Length < 0x40 || br.ReadUInt16() != 0x5A4D) return 0;
                fs.Position = 0x3C;
                int pe = br.ReadInt32();
                fs.Position = pe;
                if (br.ReadUInt32() != 0x4550) return 0;
                fs.Position = pe + 24 + 68;
                return br.ReadUInt16();
            }
        } catch { return 0; }
    }
}
'@ -ErrorAction Stop
} catch { }

# Microsoft Store "app execution aliases" are 0-byte reparse points, so their subsystem cannot be read.
# Treat them as GUI unless they are well-known console tools.
$global:ItmConsoleAliases = @('python', 'python3', 'pip', 'pip3', 'winget', 'wsl', 'bash', 'node', 'npm')

try {
    $ExecutionContext.InvokeCommand.PostCommandLookupAction = {
        param($commandName, $eventArgs)
        try {
            if ($eventArgs.CommandOrigin -ne [System.Management.Automation.CommandOrigin]::Runspace) { return }
            $cmd = $eventArgs.Command
            if ($cmd -isnot [System.Management.Automation.ApplicationInfo]) { return }
            $exe = $cmd.Path
            if ([System.IO.Path]::GetExtension($exe) -ne '.exe') { return }

            $isGui = ([ItmPe]::Subsystem($exe) -eq 2)
            if (-not $isGui -and [ItmPe]::Subsystem($exe) -eq 0) {
                $item = Get-Item -LiteralPath $exe -Force -ErrorAction SilentlyContinue
                if ($item -and $item.Length -eq 0 -and ($item.Attributes -band [System.IO.FileAttributes]::ReparsePoint)) {
                    $isGui = ($global:ItmConsoleAliases -notcontains [System.IO.Path]::GetFileNameWithoutExtension($exe).ToLowerInvariant())
                }
            }
            if (-not $isGui) { return }

            $eventArgs.CommandScriptBlock = {
                $argText = (@($args) | ForEach-Object {
                    $a = [string]$_
                    if ($a.Length -eq 0 -or $a -match '[\s"]') { '"' + ($a -replace '"', '\"') + '"' } else { $a }
                }) -join ' '
                $sp = @{ FilePath = $exe; PassThru = $true; ErrorAction = 'Stop' }
                if ($argText) { $sp['ArgumentList'] = $argText }
                try {
                    $here = (Get-Location).ProviderPath
                    if ($here -and (Test-Path -LiteralPath $here -PathType Container)) { $sp['WorkingDirectory'] = $here }
                } catch { }
                try {
                    $p = Start-Process @sp
                    Write-Host ("[ITMATRIX] Started {0} (pid {1}) in the employee's desktop session {2}." -f `
                        [System.IO.Path]::GetFileName($exe), $p.Id, $p.SessionId)
                } catch {
                    Write-Host ("[ITMATRIX] Could not start {0}: {1}" -f $exe, $_.Exception.Message)
                }
            }.GetNewClosure()
            $eventArgs.StopSearch = $true
        } catch { }
    }
} catch { }
