# ITMATRIX employee consent dialog for remote desktop access.
#
# Contract with the agent (EmployeeApprovalDialog.java):
#   * Details are passed in environment variables (ITM_ADMIN_NAME, ITM_ADMIN_EMAIL, ITM_DEVICE_NAME, ITM_TIMEOUT)
#     so a value that starts with "-" or contains quotes can never be mis-parsed as a PowerShell parameter.
#   * The script prints the line  ITM_CONSENT_SHOWN  once the dialog is really on screen.
#   * Exit codes:  10 = employee clicked "Allow"   11 = employee clicked "Deny" / closed the window
#                  13 = timed out with no answer
#     Any other exit code (1, 99, a crash, a policy block ...) means the dialog could NOT be shown. The agent
#     treats that as a failure and falls back to another dialog - it is never reported as the employee denying.

$ErrorActionPreference = 'Stop'

$AdminName  = if ($env:ITM_ADMIN_NAME)  { $env:ITM_ADMIN_NAME }  else { 'IT Administrator' }
$AdminEmail = if ($env:ITM_ADMIN_EMAIL) { $env:ITM_ADMIN_EMAIL } else { 'N/A' }
$DeviceName = if ($env:ITM_DEVICE_NAME) { $env:ITM_DEVICE_NAME } else { 'This Computer' }
$TimeoutSeconds = 60
if ($env:ITM_TIMEOUT -and ($env:ITM_TIMEOUT -as [int])) { $TimeoutSeconds = [int]$env:ITM_TIMEOUT }

try {
    Add-Type -AssemblyName System.Windows.Forms
    Add-Type -AssemblyName System.Drawing
    [System.Windows.Forms.Application]::EnableVisualStyles()

    $form = New-Object System.Windows.Forms.Form
    $form.Text = 'IT Remote Support - Consent Request'
    $form.Size = New-Object System.Drawing.Size(520, 360)
    $form.StartPosition = [System.Windows.Forms.FormStartPosition]::CenterScreen
    $form.TopMost = $true
    $form.FormBorderStyle = [System.Windows.Forms.FormBorderStyle]::FixedDialog
    $form.MaximizeBox = $false
    $form.MinimizeBox = $false
    $form.ShowInTaskbar = $true
    $form.BackColor = [System.Drawing.Color]::White

    # 11 (deny) unless the employee explicitly allows or the countdown expires
    $script:exitCode = 11

    $lblTitle = New-Object System.Windows.Forms.Label
    $lblTitle.Text = 'Remote Desktop Access Request'
    $lblTitle.Font = New-Object System.Drawing.Font('Segoe UI', 13, [System.Drawing.FontStyle]::Bold)
    $lblTitle.ForeColor = [System.Drawing.Color]::FromArgb(15, 23, 42)
    $lblTitle.Location = New-Object System.Drawing.Point(24, 18)
    $lblTitle.Size = New-Object System.Drawing.Size(460, 28)
    $form.Controls.Add($lblTitle)

    $lblSub = New-Object System.Windows.Forms.Label
    $lblSub.Text = 'An IT administrator is asking to view and control your computer.'
    $lblSub.Font = New-Object System.Drawing.Font('Segoe UI', 9)
    $lblSub.ForeColor = [System.Drawing.Color]::FromArgb(100, 116, 139)
    $lblSub.Location = New-Object System.Drawing.Point(24, 48)
    $lblSub.Size = New-Object System.Drawing.Size(460, 20)
    $form.Controls.Add($lblSub)

    $pnl = New-Object System.Windows.Forms.Panel
    $pnl.Location = New-Object System.Drawing.Point(24, 78)
    $pnl.Size = New-Object System.Drawing.Size(456, 150)
    $pnl.BackColor = [System.Drawing.Color]::FromArgb(248, 250, 252)
    $pnl.BorderStyle = [System.Windows.Forms.BorderStyle]::FixedSingle

    function Add-Line($text, $y, $bold, $color) {
        $l = New-Object System.Windows.Forms.Label
        $l.Text = $text
        $style = if ($bold) { [System.Drawing.FontStyle]::Bold } else { [System.Drawing.FontStyle]::Regular }
        $l.Font = New-Object System.Drawing.Font('Segoe UI', 9.5, $style)
        $l.ForeColor = $color
        $l.Location = New-Object System.Drawing.Point(14, $y)
        $l.Size = New-Object System.Drawing.Size(424, 40)
        $pnl.Controls.Add($l)
    }
    Add-Line ('Administrator: ' + $AdminName) 12 $true ([System.Drawing.Color]::FromArgb(30, 41, 59))
    Add-Line ('Email: ' + $AdminEmail) 36 $false ([System.Drawing.Color]::FromArgb(71, 85, 105))
    Add-Line ('Device: ' + $DeviceName) 58 $false ([System.Drawing.Color]::FromArgb(71, 85, 105))
    Add-Line 'If you allow this, the administrator can see everything on all of your screens and use your mouse and keyboard. A red bar at the top of your screen shows while sharing is active; click Stop Sharing there at any time.' 84 $false ([System.Drawing.Color]::FromArgb(37, 99, 235))
    $form.Controls.Add($pnl)

    $lblTimer = New-Object System.Windows.Forms.Label
    $lblTimer.Text = "Auto-declining in $TimeoutSeconds s..."
    $lblTimer.Font = New-Object System.Drawing.Font('Segoe UI', 8.5)
    $lblTimer.ForeColor = [System.Drawing.Color]::FromArgb(100, 116, 139)
    $lblTimer.Location = New-Object System.Drawing.Point(24, 262)
    $lblTimer.Size = New-Object System.Drawing.Size(190, 24)
    $form.Controls.Add($lblTimer)

    $btnDeny = New-Object System.Windows.Forms.Button
    $btnDeny.Text = 'Deny'
    $btnDeny.Font = New-Object System.Drawing.Font('Segoe UI', 9, [System.Drawing.FontStyle]::Bold)
    $btnDeny.Location = New-Object System.Drawing.Point(250, 252)
    $btnDeny.Size = New-Object System.Drawing.Size(100, 36)
    $btnDeny.Add_Click({ $script:exitCode = 11; $form.Close() })
    $form.Controls.Add($btnDeny)

    $btnAllow = New-Object System.Windows.Forms.Button
    $btnAllow.Text = 'Allow Access'
    $btnAllow.Font = New-Object System.Drawing.Font('Segoe UI', 9.5, [System.Drawing.FontStyle]::Bold)
    $btnAllow.Location = New-Object System.Drawing.Point(360, 252)
    $btnAllow.Size = New-Object System.Drawing.Size(120, 36)
    $btnAllow.BackColor = [System.Drawing.Color]::FromArgb(37, 99, 235)
    $btnAllow.ForeColor = [System.Drawing.Color]::White
    $btnAllow.FlatStyle = [System.Windows.Forms.FlatStyle]::Flat
    $btnAllow.FlatAppearance.BorderSize = 0
    $btnAllow.Add_Click({ $script:exitCode = 10; $form.Close() })
    $form.Controls.Add($btnAllow)

    # Deny is the default focused control so a stray Enter / Space press never grants access.
    $form.AcceptButton = $btnDeny
    $form.CancelButton = $btnDeny

    $script:remaining = $TimeoutSeconds
    $timer = New-Object System.Windows.Forms.Timer
    $timer.Interval = 1000
    $timer.Add_Tick({
        $script:remaining--
        if ($script:remaining -le 0) {
            $timer.Stop()
            $script:exitCode = 13
            $form.Close()
        } else {
            $lblTimer.Text = 'Auto-declining in ' + $script:remaining + 's...'
        }
    })

    $form.Add_Shown({
        $form.Activate()
        $form.BringToFront()
        $btnDeny.Focus() | Out-Null
        $timer.Start()
        try { [System.Media.SystemSounds]::Exclamation.Play() } catch { }
        # Tells the agent the dialog is genuinely on screen (it relays CONSENT_DISPLAYED to the admin)
        [Console]::Out.WriteLine('ITM_CONSENT_SHOWN')
        [Console]::Out.Flush()
    })

    [void]$form.ShowDialog()
    $timer.Stop()
    exit $script:exitCode
} catch {
    [Console]::Error.WriteLine('ITM_CONSENT_ERROR ' + $_.Exception.Message)
    exit 99
}
