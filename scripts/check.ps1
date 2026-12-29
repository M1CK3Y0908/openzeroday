[CmdletBinding()]
param(
    [switch]$RequireClean
)

$ErrorActionPreference = 'Stop'
$root = Split-Path -Parent $PSScriptRoot
Push-Location -LiteralPath $root

try {
    $required = @(
        'README.md',
        'PLAN.md',
        'AGENTS.md',
        'STATUS.md',
        '.gitignore',
        'docs/EVIDENCE.md',
        'docs/DEFINITION-OF-DONE.md',
        'docs/FEATURE-TEMPLATE.md',
        'docs/PARITY-TEMPLATE.md',
        'docs/templates/batch-report.md',
        'docs/templates/evidence-index.md',
        'docs/templates/reference-manifest.md',
        'prompts/README.md',
        'prompts/MASTER-PROMPT.md',
        'prompts/01-intake.md',
        'prompts/02-static-recon.md',
        'prompts/03-parity-harness.md',
        'prompts/04-core-runtime.md',
        'prompts/05-p0-slices.md',
        'prompts/06-integrations.md',
        'prompts/07-remaining-features.md',
        'prompts/08-hardening.md',
        'prompts/09-release.md',
        'reports/B00-bootstrap.md'
    )

    $missing = @($required | Where-Object { -not (Test-Path -LiteralPath (Join-Path $root $_) -PathType Leaf) })
    if ($missing.Count -gt 0) {
        throw "Missing required files: $($missing -join ', ')"
    }

    $problems = @()
    $allowedStatuses = @('TODO', 'IN_PROGRESS', 'BLOCKED', 'DONE')
    $statusLines = @(Get-Content -LiteralPath (Join-Path $root 'STATUS.md') -Encoding UTF8 |
        Where-Object { $_ -match '^\|\s*B\d+[a-z]?\s*\|' })

    if ($statusLines.Count -eq 0) {
        $problems += 'STATUS.md has no batch rows (expected rows like | B01 | ... |).'
    }

    foreach ($line in $statusLines) {
        $cells = @($line.Split('|') | ForEach-Object { $_.Trim() })
        if ($cells.Count -lt 5) {
            $problems += "Cannot parse STATUS.md row: $line"
            continue
        }

        $batch = $cells[1]
        $status = $cells[3].Replace([string][char]96, '').Trim()
        if ($status -notin $allowedStatuses) {
            $problems += "$batch has status '$status'; allowed: $($allowedStatuses -join ', ')"
        }

        if ($status -eq 'DONE') {
            $batchNumber = $batch -replace '^B', ''
            $report = @(Get-ChildItem -LiteralPath (Join-Path $root 'reports') -File -ErrorAction SilentlyContinue |
                Where-Object { $_.Name -like "B$batchNumber-*.md" })
            if ($report.Count -eq 0) {
                $problems += "$batch is DONE but reports/B$batchNumber-*.md does not exist."
            }
        }
    }

    if ($problems.Count -gt 0) {
        throw ($problems -join [Environment]::NewLine)
    }

    # Block accidental commits of reference builds, evidence originals, secrets and binary artifacts.
    # If a legitimate open-source binary dependency is ever needed, document the exception in the
    # repository rules first rather than removing this check.
    $tracked = @(git ls-files)
    $forbiddenPathPattern = '^(reference|evidence|work|captures|secrets|credentials)/'
    $forbiddenExtensionPattern = '\.(exe|dll|msi|dmp|pdb|asar|pak|apk|ipa|dmg|iso|zip|7z|rar|pfx|pem|key|crt)$'
    $forbidden = @($tracked | Where-Object {
        $_ -match $forbiddenPathPattern -or $_ -match $forbiddenExtensionPattern
    })
    if ($forbidden.Count -gt 0) {
        throw "Tracked files violate repository rules (reference build / evidence / secret / binary):`n  $($forbidden -join "`n  ")"
    }

    $gitDiff = & git diff --check 2>&1 | Out-String
    if ($LASTEXITCODE -ne 0) {
        throw "git diff --check failed:`n$gitDiff"
    }

    if ($RequireClean) {
        $dirty = @(& git status --porcelain)
        if ($dirty.Count -gt 0) {
            throw "Working tree is dirty (-RequireClean):`n  $($dirty -join "`n  ")"
        }
    }

    Write-Host "OpenZeroDay repository check passed: $($required.Count) baseline files; $($statusLines.Count) batch states; no forbidden tracked files."
}
finally {
    Pop-Location
}
