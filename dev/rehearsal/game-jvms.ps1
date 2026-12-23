# Prints one line per running game JVM (a dev or production Minecraft client or modded
# server), nothing when the PC is free. Gradle's own JVMs are left out, except a wrapper
# that was asked for a game: it builds now and starts the game later.
Get-CimInstance Win32_Process -Filter "Name = 'java.exe' OR Name = 'javaw.exe'" |
    Where-Object { ($_.CommandLine -match '(?i)knot|net\.minecraft|cpw\.mods|bootstraplauncher|minecraftforge|neoforged' -and
                    $_.CommandLine -notmatch 'GradleDaemon|GradleWrapperMain|GradleWorkerMain|gradle-launcher|gradle-wrapper') -or
                   $_.CommandLine -match 'gradle-wrapper.*\brun(Pack)?(Client|Server)\b' } |
    ForEach-Object { "{0} {1}" -f $_.ProcessId, $_.CommandLine.Substring(0, [Math]::Min(160, $_.CommandLine.Length)) }
