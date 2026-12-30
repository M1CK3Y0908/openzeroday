param(
    [Parameter(Mandatory = $true)][int]$Hwnd,
    [ValidateSet('click', 'key')][string]$Action = 'click',
    [int]$X = 0,
    [int]$Y = 0,
    [int]$VK = 0
)

$ErrorActionPreference = 'Stop'
Add-Type @"
using System;
using System.Runtime.InteropServices;
public static class WinInput {
    [DllImport("user32.dll", SetLastError=true)]
    public static extern bool PostMessage(IntPtr hWnd, uint msg, IntPtr wParam, IntPtr lParam);
}
"@

$h = [IntPtr]$Hwnd
if ($Action -eq 'click') {
    $lp = [IntPtr](($Y -shl 16) -bor ($X -band 0xFFFF))
    [void][WinInput]::PostMessage($h, 0x0200, [IntPtr]0, $lp)      # WM_MOUSEMOVE
    Start-Sleep -Milliseconds 120
    [void][WinInput]::PostMessage($h, 0x0201, [IntPtr]1, $lp)      # WM_LBUTTONDOWN
    Start-Sleep -Milliseconds 80
    [void][WinInput]::PostMessage($h, 0x0202, [IntPtr]0, $lp)      # WM_LBUTTONUP
    "click posted at client ($X,$Y)"
}
else {
    $down = [IntPtr]1
    $up = [IntPtr]0xC0000001
    [void][WinInput]::PostMessage($h, 0x0100, [IntPtr]$VK, $down)  # WM_KEYDOWN
    Start-Sleep -Milliseconds 80
    [void][WinInput]::PostMessage($h, 0x0101, [IntPtr]$VK, $up)    # WM_KEYUP
    "key posted VK=$VK"
}
