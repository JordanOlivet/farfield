# Waits until no game or dev run of any session is alive; gives up after 30 minutes.
# Exit 0 when the way is clear, exit 3 when a game still runs at the deadline.
$deadline = (Get-Date).AddMinutes(30)
while ($true) {
    $games = Get-CimInstance Win32_Process -Filter "Name = 'java.exe' OR Name = 'javaw.exe'" | Where-Object {
        $_.CommandLine -match 'KnotClient|KnotServer|BootstrapLauncher|net\.minecraft\.(client\.main|server)\.Main|nogui|--gameDir|runClient|runServer'
    }
    if (-not $games) {
        "no game running at " + (Get-Date -Format "HH:mm:ss")
        exit 0
    }
    if ((Get-Date) -gt $deadline) {
        "still running after 30 min: " + ($games | ForEach-Object { $_.ProcessId }) -join ' '
        exit 3
    }
    Start-Sleep -Seconds 10
}
