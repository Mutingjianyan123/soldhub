$ErrorActionPreference = 'Stop'
. "$PSScriptRoot\env.ps1"
& "$PSScriptRoot\network.ps1"
& "$PSScriptRoot\net-build.ps1"
$publish = Join-Path $Build 'windows-publish'
& dotnet publish "$Root\desktop\Jianlian.csproj" -c Release -r win-x64 --self-contained true -o $publish
if ($LASTEXITCODE) { throw 'Windows publish failed.' }
$target = Join-Path $Build 'plugin-runtime'
New-Item -ItemType Directory -Path $target -Force | Out-Null
Copy-Item -Path "$publish\*" -Destination $target -Recurse -Force
New-Item -ItemType Directory -Path "$target\peer" -Force | Out-Null
Copy-Item -LiteralPath "$Build\peer21\jre", "$Build\peer21\lib" -Destination "$target\peer" -Recurse -Force
Get-Item -LiteralPath "$target\Jianlian.exe" | Select-Object Name, Length
