<#
  Upload a mod JAR to CurseForge Upload API using CURSEFORGE_PROJECT_ID and CURSEFORGE_TOKEN
  from environment variables or local gitignored .env file.
  Usage:
    powershell -ExecutionPolicy Bypass -File tools/publish_curseforge.ps1 `
      -Jar build/libs/Rhythm-of-the-Racket-1.0.0-mc1.20.1-forge.jar `
      -McVersion 1.20.1 -Loader Forge -JavaVersion "Java 17" `
      -DisplayName "Rhythm of the Racket 1.0.0 (MC 1.20.1 Forge)"
#>
param(
	[Parameter(Mandatory = $true)][string]$Jar,
	[Parameter(Mandatory = $true)][string]$McVersion,
	[Parameter(Mandatory = $true)][ValidateSet('Fabric','Forge','NeoForge')][string]$Loader,
	[string]$JavaVersion = 'Java 17',
	[string]$DisplayName,
	[ValidateSet('release','beta','alpha')][string]$ReleaseType = 'release',
	[string]$NotesSection = '1.0.0',
	[string]$NotesFile = 'CHANGELOG.md',
	[string]$ProjectId = $env:CURSEFORGE_PROJECT_ID,
	[string]$Token = $env:CURSEFORGE_TOKEN,
	[string]$BaseUrl = 'https://minecraft.curseforge.com'
)

$ErrorActionPreference = 'Stop'

if (-not (Test-Path $Jar)) { throw "Jar not found: $Jar" }

# Load fallback values from local .env (gitignored)
if ((Test-Path '.env') -and (-not $ProjectId -or -not $Token)) {
	foreach ($line in (Get-Content -Encoding UTF8 '.env')) {
		if ($line -match '^\s*CURSEFORGE_PROJECT_ID\s*=\s*(.+)$' -and -not $ProjectId) { $ProjectId = $Matches[1].Trim() }
		if ($line -match '^\s*CURSEFORGE_TOKEN\s*=\s*(.+)$' -and -not $Token) { $Token = $Matches[1].Trim() }
	}
}
if (-not $ProjectId) { throw 'CURSEFORGE_PROJECT_ID is required' }
if (-not $Token) { throw 'CURSEFORGE_TOKEN is required' }

$headers = @{
	'X-Api-Token' = $Token
	'Accept'      = 'application/json'
}

Write-Host "[CF] Fetching CurseForge game version IDs from $BaseUrl ..."
$allVersions = Invoke-RestMethod -Uri "$BaseUrl/api/game/versions" -Headers $headers -TimeoutSec 30

function Find-VersionId([string]$name, [string]$kind) {
	$matches = @($allVersions | Where-Object { $_.name -eq $name })
	if ($matches.Count -eq 0) { throw "CurseForge version not found for $kind`: $name" }
	return [int]($matches | Sort-Object id -Descending | Select-Object -First 1).id
}

$gameVersionIds = @(
	(Find-VersionId $McVersion 'MC'),
	(Find-VersionId $Loader 'Loader'),
	(Find-VersionId $JavaVersion 'Java'),
	(Find-VersionId 'Client' 'Env'),
	(Find-VersionId 'Server' 'Env')
)

$changelog = ''
if (Test-Path $NotesFile) {
	$lines = Get-Content -Encoding UTF8 $NotesFile
	$start = ($lines | Select-String -Pattern "^##\s*\[?$([regex]::Escape($NotesSection))\]?" | Select-Object -First 1).LineNumber
	if ($start) {
		$rest = $lines[$start..($lines.Count - 1)]
		$end = ($rest | Select-String -Pattern '^##\s' | Select-Object -First 1).LineNumber
		$changelog = ($(if ($end) { $rest[0..($end - 2)] } else { $rest }) -join "`n").Trim()
	}
}
if (-not $changelog) { $changelog = "Rhythm of the Racket $NotesSection ($McVersion $Loader)" }
if (-not $DisplayName) { $DisplayName = Split-Path $Jar -Leaf }

$projects = @(
	@{ slug = 'playeranimator'; type = 'optionalDependency' },
	@{ slug = 'touhou-little-maid'; type = 'optionalDependency' }
)
if ($Loader -eq 'Fabric') {
	$projects = @(@{ slug = 'fabric-api'; type = 'requiredDependency' }, @{ slug = 'modmenu'; type = 'optionalDependency' }) + $projects
}

$metadata = @{
	changelog     = $changelog
	changelogType = 'markdown'
	displayName   = $DisplayName
	gameVersions  = $gameVersionIds
	releaseType   = $ReleaseType
	relations     = @{ projects = $projects }
} | ConvertTo-Json -Depth 6 -Compress

Add-Type -AssemblyName System.Net.Http
$client = New-Object System.Net.Http.HttpClient
$client.DefaultRequestHeaders.Add('X-Api-Token', $Token)
$client.Timeout = [TimeSpan]::FromMinutes(5)

try {
	$content = New-Object System.Net.Http.MultipartFormDataContent
	$metaContent = New-Object System.Net.Http.StringContent($metadata, [System.Text.Encoding]::UTF8, 'application/json')
	$content.Add($metaContent, 'metadata')

	$fileBytes = [System.IO.File]::ReadAllBytes((Resolve-Path $Jar).Path)
	$fileContent = New-Object System.Net.Http.ByteArrayContent($fileBytes)
	$fileContent.Headers.ContentType = [System.Net.Http.Headers.MediaTypeHeaderValue]::Parse('application/java-archive')
	$content.Add($fileContent, 'file', (Split-Path $Jar -Leaf))

	Write-Host "[CF] Uploading $(Split-Path $Jar -Leaf) -> project $ProjectId ($McVersion / $Loader / $ReleaseType)..."
	$resp = $client.PostAsync("$BaseUrl/api/projects/$ProjectId/upload-file", $content).GetAwaiter().GetResult()
	$respText = $resp.Content.ReadAsStringAsync().GetAwaiter().GetResult()
	if (-not $resp.IsSuccessStatusCode) {
		throw "CurseForge upload failed (HTTP $([int]$resp.StatusCode)): $respText"
	}
	Write-Host "[CF] Upload succeeded: $respText"
} finally {
	$client.Dispose()
}
