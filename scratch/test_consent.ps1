param (
    [string]$AdminName = "IT Administrator",
    [string]$AdminEmail = "admin@company.com",
    [string]$DeviceName = "Dell Latitude 5420",
    [int]$TimeoutSeconds = 5
)

Add-Type -AssemblyName System.Windows.Forms
Add-Type -AssemblyName System.Drawing

[System.Windows.Forms.Application]::EnableVisualStyles()

$form = New-Object System.Windows.Forms.Form
$form.Text = "IT Remote Support - Consent Request"
$form.Size = New-Object System.Drawing.Size(500, 320)
$form.StartPosition = [System.Windows.Forms.FormStartPosition]::CenterScreen
$form.TopMost = $true
$form.FormBorderStyle = [System.Windows.Forms.FormBorderStyle]::FixedDialog
$form.MaximizeBox = $false
$form.MinimizeBox = $false
$form.ShowInTaskbar = $true
$form.BackColor = [System.Drawing.Color]::White

# Exit code tracking: 0 = Approved, 1 = Denied
$script:exitCode = 1

# Header Label
$lblTitle = New-Object System.Windows.Forms.Label
$lblTitle.Text = "Remote Desktop Access Request"
$lblTitle.Font = New-Object System.Drawing.Font("Segoe UI", 13, [System.Drawing.FontStyle]::Bold)
$lblTitle.ForeColor = [System.Drawing.Color]::FromArgb(15, 23, 42)
$lblTitle.Location = New-Object System.Drawing.Point(24, 18)
$lblTitle.Size = New-Object System.Drawing.Size(440, 28)
$form.Controls.Add($lblTitle)

$lblSub = New-Object System.Windows.Forms.Label
$lblSub.Text = "An IT administrator has requested remote access to your laptop."
$lblSub.Font = New-Object System.Drawing.Font("Segoe UI", 9)
$lblSub.ForeColor = [System.Drawing.Color]::FromArgb(100, 116, 139)
$lblSub.Location = New-Object System.Drawing.Point(24, 48)
$lblSub.Size = New-Object System.Drawing.Size(440, 20)
$form.Controls.Add($lblSub)

# Details Group Box / Panel
$pnlInfo = New-Object System.Windows.Forms.Panel
$pnlInfo.Location = New-Object System.Drawing.Point(24, 75)
$pnlInfo.Size = New-Object System.Drawing.Size(436, 120)
$pnlInfo.BackColor = [System.Drawing.Color]::FromArgb(248, 250, 252)
$pnlInfo.BorderStyle = [System.Windows.Forms.BorderStyle]::FixedSingle

$lblAdmin = New-Object System.Windows.Forms.Label
$lblAdmin.Text = "Administrator: " + $AdminName
$lblAdmin.Font = New-Object System.Drawing.Font("Segoe UI", 9.5, [System.Drawing.FontStyle]::Bold)
$lblAdmin.ForeColor = [System.Drawing.Color]::FromArgb(30, 41, 59)
$lblAdmin.Location = New-Object System.Drawing.Point(16, 14)
$lblAdmin.Size = New-Object System.Drawing.Size(400, 22)
$pnlInfo.Controls.Add($lblAdmin)

$lblEmail = New-Object System.Windows.Forms.Label
$lblEmail.Text = "Email: " + $(if ($AdminEmail) { $AdminEmail } else { "N/A" })
$lblEmail.Font = New-Object System.Drawing.Font("Segoe UI", 9)
$lblEmail.ForeColor = [System.Drawing.Color]::FromArgb(71, 85, 105)
$lblEmail.Location = New-Object System.Drawing.Point(16, 38)
$lblEmail.Size = New-Object System.Drawing.Size(400, 20)
$pnlInfo.Controls.Add($lblEmail)

$lblDev = New-Object System.Windows.Forms.Label
$lblDev.Text = "Target Device: " + $DeviceName
$lblDev.Font = New-Object System.Drawing.Font("Segoe UI", 9)
$lblDev.ForeColor = [System.Drawing.Color]::FromArgb(71, 85, 105)
$lblDev.Location = New-Object System.Drawing.Point(16, 60)
$lblDev.Size = New-Object System.Drawing.Size(400, 20)
$pnlInfo.Controls.Add($lblDev)

$lblNotice = New-Object System.Windows.Forms.Label
$lblNotice.Text = "You will be able to disconnect and end remote access at any time."
$lblNotice.Font = New-Object System.Drawing.Font("Segoe UI", 8.5, [System.Drawing.FontStyle]::Italic)
$lblNotice.ForeColor = [System.Drawing.Color]::FromArgb(37, 99, 235)
$lblNotice.Location = New-Object System.Drawing.Point(16, 86)
$lblNotice.Size = New-Object System.Drawing.Size(400, 20)
$pnlInfo.Controls.Add($lblNotice)

$form.Controls.Add($pnlInfo)

# Timer label
$lblTimer = New-Object System.Windows.Forms.Label
$lblTimer.Text = "Auto-declining in $TimeoutSeconds s..."
$lblTimer.Font = New-Object System.Drawing.Font("Segoe UI", 8.5)
$lblTimer.ForeColor = [System.Drawing.Color]::FromArgb(148, 163, 184)
$lblTimer.Location = New-Object System.Drawing.Point(24, 218)
$lblTimer.Size = New-Object System.Drawing.Size(180, 24)
$form.Controls.Add($lblTimer)

# Buttons
$btnDeny = New-Object System.Windows.Forms.Button
$btnDeny.Text = "Deny"
$btnDeny.Font = New-Object System.Drawing.Font("Segoe UI", 9, [System.Drawing.FontStyle]::Bold)
$btnDeny.Location = New-Object System.Drawing.Point(230, 212)
$btnDeny.Size = New-Object System.Drawing.Size(100, 36)
$btnDeny.BackColor = [System.Drawing.Color]::FromArgb(241, 245, 249)
$btnDeny.ForeColor = [System.Drawing.Color]::FromArgb(71, 85, 105)
$btnDeny.FlatStyle = [System.Windows.Forms.FlatStyle]::Flat
$btnDeny.FlatAppearance.BorderColor = [System.Drawing.Color]::FromArgb(203, 213, 225)
$btnDeny.Add_Click({
    $script:exitCode = 1
    $form.Close()
})
$form.Controls.Add($btnDeny)

$btnAllow = New-Object System.Windows.Forms.Button
$btnAllow.Text = "Allow Access"
$btnAllow.Font = New-Object System.Drawing.Font("Segoe UI", 9.5, [System.Drawing.FontStyle]::Bold)
$btnAllow.Location = New-Object System.Drawing.Point(340, 212)
$btnAllow.Size = New-Object System.Drawing.Size(120, 36)
$btnAllow.BackColor = [System.Drawing.Color]::FromArgb(37, 99, 235)
$btnAllow.ForeColor = [System.Drawing.Color]::White
$btnAllow.FlatStyle = [System.Windows.Forms.FlatStyle]::Flat
$btnAllow.FlatAppearance.BorderSize = 0
$btnAllow.Add_Click({
    $script:exitCode = 0
    $form.Close()
})
$form.Controls.Add($btnAllow)

# Countdown timer
$script:remaining = $TimeoutSeconds
$timer = New-Object System.Windows.Forms.Timer
$timer.Interval = 1000
$timer.Add_Tick({
    $script:remaining--
    if ($script:remaining -le 0) {
        $timer.Stop()
        $script:exitCode = 1
        $form.Close()
    } else {
        $lblTimer.Text = "Auto-declining in " + $script:remaining + "s..."
    }
})
$timer.Start()

# Sound alert
try {
    [System.Media.SystemSounds]::Exclamation.Play()
} catch {}

$form.Add_Shown({
    $form.Activate()
    $form.BringToFront()
    $btnAllow.Focus()
})

$form.ShowDialog() | Out-Null
$timer.Stop()
exit $script:exitCode
