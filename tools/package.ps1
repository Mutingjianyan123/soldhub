param([switch]$WindowsOnly)
$ErrorActionPreference='Stop'
. "$PSScriptRoot\env.ps1"
$stage=Join-Path $Build ('package-'+[Guid]::NewGuid().ToString('N'))
New-Item -ItemType Directory -Path $stage | Out-Null
New-Item -ItemType Directory -Path $Release -Force | Out-Null
Copy-Item -LiteralPath "$Root\plugin" -Destination "$stage\Jianlian" -Recurse
$folder="$stage\Jianlian"
if(!(Test-Path -LiteralPath "$Build\plugin-runtime\Jianlian.exe")){throw 'Run tools/build-windows.ps1 before packaging.'}
New-Item -ItemType Directory -Path "$folder\plugins\jianlian\bin" -Force | Out-Null
Copy-Item -Path "$Build\plugin-runtime\*" -Destination "$folder\plugins\jianlian\bin" -Recurse -Force
# install.ps1 resolves the actual executable path on the destination PC.
[IO.File]::WriteAllText("$folder\plugins\jianlian\.mcp.json",'{"mcpServers":{"jianlian":{"command":"./bin/Jianlian.exe","args":["--mcp"]}}}')
Copy-Item -Path "$Root\docs\*.md" -Destination $folder
Copy-Item -LiteralPath "$Root\LICENSE", "$Root\THIRD_PARTY_NOTICES.md" -Destination $folder
Copy-Item -LiteralPath "$Root\third-party" -Destination $folder -Recurse
Add-Type -AssemblyName System.IO.Compression.FileSystem
$archive="$Release\Jianlian-Windows-1.0.0.zip"
[IO.Compression.ZipFile]::CreateFromDirectory($folder,"$stage\package.zip",[IO.Compression.CompressionLevel]::Optimal,$true)
Copy-Item -LiteralPath "$stage\package.zip" -Destination $archive -Force
$artifacts=@($archive)
if(!$WindowsOnly){$artifacts+="$Release\Jianlian-1.0.0.apk"}
Get-FileHash -LiteralPath $artifacts | ForEach-Object { $_.Hash+'  '+[IO.Path]::GetFileName($_.Path) } | Set-Content -LiteralPath "$Release\SHA256.txt" -Encoding ascii
Get-ChildItem -LiteralPath $Release | Select-Object Name,Length
