<#
  Publish a GitHub Release with one or more JAR assets (idempotent).
  Uses Windows certificate store via Invoke-RestMethod and git credential fill (no token printed).
#>
param(
	[Parameter(Mandatory = $true)][string]$Tag,
	[Parameter(Mandatory = $true)][string[]]$Jars,
	[string]$Title,
	[string]$NotesSection = '1.0.0',
	[string]$NotesFile = 'CHANGELOG.md',
	[string]$Repo = 'HIROaaaa/pingpong-mod'
)

$ErrorActionPreference = 'Stop'
$env:GIT_TERMINAL_PROMPT = '0'

$jarList = @()
foreach ($entry in $Jars) {
	foreach ($part in ($entry -split ',')) {
		$p = $part.Trim()
		if ($p) { $jarList += $p }
	}
}
$Jars = $jarList

foreach ($j in $Jars) {
	if (-not (Test-Path $j)) { throw "Jar not found: $j" }
}

$cred = "protocol=https`nhost=github.com`n`n" | git credential fill 2>$null
$token = (($cred -split "`n" | Where-Object { $_ -like 'password=*' }) -replace '^password=', '').Trim()
if (-not $token) { throw 'GitHub token missing in git credential manager' }

$headers = @{
	Authorization          = "Bearer $token"
	Accept                 = 'application/vnd.github+json'
	'User-Agent'           = 'pingpong-release'
	'X-GitHub-Api-Version' = '2022-11-28'
}
$api = "https://api.github.com/repos/$Repo"

$notes = ''
if (Test-Path $NotesFile) {
	$lines = Get-Content -Encoding UTF8 $NotesFile
	$start = ($lines | Select-String -Pattern "^##\s*\[?$([regex]::Escape($NotesSection))\]?" | Select-Object -First 1).LineNumber
	if ($start) {
		$rest = $lines[$start..($lines.Count - 1)]
		$end = ($rest | Select-String -Pattern '^##\s' | Select-Object -First 1).LineNumber
		$notes = ($(if ($end) { $rest[0..($end - 2)] } else { $rest }) -join "`n").Trim()
	}
}
if (-not $notes) { $notes = "Release $Tag" }
if (-not $Title) { $Title = "$Tag" }

$body = @{ tag_name = $Tag; name = $Title; body = $notes; draft = $false; prerelease = $false } | ConvertTo-Json -Depth 5
$bytes = [System.Text.Encoding]::UTF8.GetBytes($body)

$existing = $null
try { $existing = Invoke-RestMethod -Uri "$api/releases/tags/$Tag" -Headers $headers } catch { $existing = $null }
if ($existing) {
	$release = Invoke-RestMethod -Method Patch -Uri "$api/releases/$($existing.id)" -Headers $headers -Body $bytes -ContentType 'application/json; charset=utf-8'
	Write-Host "[UPDATE] Release updated: $($release.html_url)"
} else {
	$release = Invoke-RestMethod -Method Post -Uri "$api/releases" -Headers $headers -Body $bytes -ContentType 'application/json; charset=utf-8'
	Write-Host "[CREATE] Release created: $($release.html_url)"
}

foreach ($j in $Jars) {
	$fileName = Split-Path $j -Leaf
	$sameName = $release.assets | Where-Object { $_.name -eq $fileName } | Select-Object -First 1
	if ($sameName) {
		Invoke-RestMethod -Method Delete -Uri "$api/releases/assets/$($sameName.id)" -Headers $headers | Out-Null
		Write-Host "[REPLACE] Deleted previous asset: $fileName"
	}
	$uploadUrl = "https://uploads.github.com/repos/$Repo/releases/$($release.id)/assets?name=$([uri]::EscapeDataString($fileName))"
	$asset = Invoke-RestMethod -Method Post -Uri $uploadUrl -Headers $headers -InFile $j -ContentType 'application/java-archive'
	Write-Host "[UPLOADED] $($asset.name) ($($asset.size) bytes)"
}

$check = Invoke-RestMethod -Uri "$api/releases/tags/$Tag" -Headers $headers
Write-Host "[VERIFY] Tag=$($check.tag_name) Title=$($check.name) URL=$($check.html_url)"
$check.assets | ForEach-Object { Write-Host "  - $($_.name) : $($_.size) bytes" }
