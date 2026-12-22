$ErrorActionPreference = 'Stop'
$cli = (Get-Command codex.exe -ErrorAction Stop).Source
$dir = Join-Path $PSScriptRoot 'plugins\jianlian'
$exe = Join-Path $dir 'bin\Jianlian.exe'
if (!(Test-Path -LiteralPath "$dir\bin\hostpolicy.dll")) {
    $runtimes = & dotnet --list-runtimes
    foreach ($name in 'Microsoft.NETCore.App','Microsoft.WindowsDesktop.App','Microsoft.AspNetCore.App') {
        if (!($runtimes -match ('^' + [regex]::Escape($name) + ' 8\.'))) {
            throw "Install the x64 .NET 8 runtime for $name before installing Jianlian."
        }
    }
}
foreach ($path in $exe,"$dir\bin\peer\jre\bin\java.exe","$dir\bin\peer\lib\channel.jar","$dir\assets\card.html") {
    if (!(Test-Path -LiteralPath $path -PathType Leaf)) { throw "Missing file $path" }
}
# The Windows host launches stdio tools with the workspace as their working directory.
$config = @{mcpServers=@{jianlian=@{command=$exe;args=@('--mcp')}}}
[IO.File]::WriteAllText("$dir\.mcp.json", ($config | ConvertTo-Json -Depth 5), [Text.UTF8Encoding]::new($false))
& $cli plugin marketplace add $PSScriptRoot --json
if ($LASTEXITCODE) { throw 'Could not register the local marketplace' }
& $cli plugin add 'jianlian@jianlian-local' --json
if ($LASTEXITCODE) { throw 'Could not install the plugin' }
$list = (& $cli plugin list --marketplace jianlian-local --json | Out-String) | ConvertFrom-Json
if (!($list.installed | Where-Object { $_.pluginId -eq 'jianlian@jianlian-local' -and $_.enabled })) {
    throw 'Jianlian was not enabled'
}
Write-Output 'Jianlian is installed. Open a new local chat to connect your phone.'
