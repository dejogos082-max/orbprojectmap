# ORBE root ZIP watcher
# Place one or more project ZIPs in the repository root. This script overlays
# their contents, removes the ZIPs, commits the resulting project changes, and
# pushes to main so the existing APK workflow runs.

$ErrorActionPreference = "Stop"
$RepoRoot = $PSScriptRoot
$ProtectedWorkflow = ".github/workflows/orbe-debug-apk.yml"
$PollSeconds = 5

Add-Type -AssemblyName System.IO.Compression
Add-Type -AssemblyName System.IO.Compression.FileSystem

function Get-RelativeZipPath([string]$EntryName) {
    $p = $EntryName.Replace("\", "/").TrimStart("/")
    if ([string]::IsNullOrWhiteSpace($p)) { return "" }
    $parts = $p.Split("/")
    if ($parts -contains ".." -or $parts -contains "." -or $p -match "^[A-Za-z]:") {
        throw "Caminho inseguro no ZIP: $EntryName"
    }
    if ($parts[0] -eq ".git") {
        throw "O ZIP não pode conter a pasta .git."
    }
    return $p
}

function Wait-ZipReady([string]$Path) {
    $lastLength = -1L
    $stableCount = 0
    while ($stableCount -lt 3) {
        Start-Sleep -Seconds 2
        if (-not (Test-Path -LiteralPath $Path -PathType Leaf)) {
            return $false
        }
        $length = (Get-Item -LiteralPath $Path).Length
        if ($length -gt 0 -and $length -eq $lastLength) {
            $stableCount++
        } else {
            $stableCount = 0
        }
        $lastLength = $length
    }
    return $true
}

function Apply-RootZip([string[]]$ZipPaths) {
    $branch = (& git -C $RepoRoot branch --show-current).Trim()
    if ($LASTEXITCODE -ne 0 -or $branch -ne "main") {
        throw "O repositório precisa estar na branch main. Branch atual: $branch"
    }

    $statusLines = @(& git -C $RepoRoot status --porcelain --untracked-files=all)
    if ($LASTEXITCODE -ne 0) { throw "Não foi possível verificar o estado do Git." }

    $zipNames = @($ZipPaths | ForEach-Object { [IO.Path]::GetFileName($_) })
    $otherChanges = @()
    foreach ($line in $statusLines) {
        $pathText = $line.Substring(3).Trim()
        if ($pathText.StartsWith('"') -and $pathText.EndsWith('"')) {
            $pathText = $pathText.Trim('"')
        }
        if ($zipNames -notcontains $pathText) {
            $otherChanges += $line
        }
    }
    if ($otherChanges.Count -gt 0) {
        Write-Warning "Existem alterações locais fora dos ZIPs. Nenhum arquivo será aplicado. Faça commit ou descarte essas alterações e tente novamente."
        $otherChanges | ForEach-Object { Write-Host $_ }
        return
    }

    $appliedAny = $false
    foreach ($zipPath in $ZipPaths) {
        if (-not (Wait-ZipReady $zipPath)) {
            Write-Warning "ZIP desapareceu antes de ser processado: $zipPath"
            continue
        }

        $archive = [IO.Compression.ZipFile]::OpenRead($zipPath)
        try {
            $entries = @($archive.Entries | Where-Object { $_.FullName -and -not $_.FullName.EndsWith("/") })
            if ($entries.Count -eq 0) { throw "ZIP vazio: $([IO.Path]::GetFileName($zipPath))" }

            $paths = @($entries | ForEach-Object { Get-RelativeZipPath $_.FullName })
            $firstParts = @($paths | ForEach-Object { $_.Split("/")[0] } | Select-Object -Unique)
            $hasRootFile = @($paths | Where-Object { $_ -notmatch "/" }).Count -gt 0
            $stripFolder = $false
            $commonRoot = ""
            if (-not $hasRootFile -and $firstParts.Count -eq 1) {
                $commonRoot = $firstParts[0]
                if ($paths | Where-Object { $_ -ne $commonRoot -and $_.StartsWith("$commonRoot/") }) {
                    $stripFolder = $true
                }
            }

            foreach ($entry in $entries) {
                $relative = Get-RelativeZipPath $entry.FullName
                if ($stripFolder) {
                    if ($relative -eq $commonRoot) { continue }
                    if (-not $relative.StartsWith("$commonRoot/")) {
                        throw "Estrutura inesperada no ZIP: $relative"
                    }
                    $relative = $relative.Substring($commonRoot.Length + 1)
                }

                if ($relative -eq $ProtectedWorkflow) {
                    Write-Host "Preservando workflow existente: $ProtectedWorkflow"
                    continue
                }

                $target = [IO.Path]::GetFullPath((Join-Path $RepoRoot ($relative.Replace("/", [IO.Path]::DirectorySeparatorChar))))
                $rootPrefix = [IO.Path]::GetFullPath($RepoRoot).TrimEnd([IO.Path]::DirectorySeparatorChar) + [IO.Path]::DirectorySeparatorChar
                if (-not $target.StartsWith($rootPrefix, [StringComparison]::OrdinalIgnoreCase)) {
                    throw "Destino fora da raiz do projeto: $relative"
                }

                # Reject symbolic links in ZIP archives.
                $unixMode = ($entry.ExternalAttributes -shr 16) -band 0xF000
                if ($unixMode -eq 0xA000) { throw "O ZIP contém link simbólico não permitido: $relative" }

                $parent = Split-Path -Parent $target
                if (-not (Test-Path -LiteralPath $parent)) {
                    New-Item -ItemType Directory -Path $parent -Force | Out-Null
                }

                $inputStream = $entry.Open()
                $outputStream = [IO.File]::Open($target, [IO.FileMode]::Create, [IO.FileAccess]::Write, [IO.FileShare]::None)
                try { $inputStream.CopyTo($outputStream) }
                finally {
                    $outputStream.Dispose()
                    $inputStream.Dispose()
                }
                $appliedAny = $true
            }
        }
        finally {
            $archive.Dispose()
        }

        Remove-Item -LiteralPath $zipPath -Force
        Write-Host "ZIP aplicado e removido: $([IO.Path]::GetFileName($zipPath))"
    }

    if (-not $appliedAny) {
        Write-Host "Nenhum arquivo de projeto foi alterado; não haverá commit nem compilação."
        return
    }

    & git -C $RepoRoot add -A
    if ($LASTEXITCODE -ne 0) { throw "git add falhou." }

    & git -C $RepoRoot diff --cached --quiet
    if ($LASTEXITCODE -eq 0) {
        Write-Host "Não há diferenças para commit."
        return
    }

    $stamp = Get-Date -Format "yyyy-MM-dd HH:mm:ss"
    & git -C $RepoRoot commit -m "Atualizar projeto ORBE via ZIP da raiz ($stamp)"
    if ($LASTEXITCODE -ne 0) { throw "git commit falhou." }

    & git -C $RepoRoot push origin main
    if ($LASTEXITCODE -ne 0) { throw "git push falhou. O commit está local; corrija a autenticação/conexão e execute git push origin main." }

    Write-Host "Atualização enviada para main. O workflow existente deve iniciar a compilação do APK automaticamente."
}

if (-not (Test-Path -LiteralPath (Join-Path $RepoRoot ".git"))) {
    throw "Este script deve ficar na raiz de um clone Git do ORBE."
}
if (-not (Get-Command git -ErrorAction SilentlyContinue)) {
    throw "Git não está instalado ou não está no PATH."
}

Write-Host "ORBE ZIP Watcher ativo. Monitorando ZIPs na raiz: $RepoRoot"
Write-Host "Copie um ZIP para a raiz. Ctrl+C encerra o monitor."

while ($true) {
    try {
        $zips = @(Get-ChildItem -LiteralPath $RepoRoot -Filter "*.zip" -File | Sort-Object LastWriteTime)
        if ($zips.Count -gt 0) {
            Apply-RootZip @($zips | ForEach-Object { $_.FullName })
        }
    }
    catch {
        Write-Error $_
    }
    Start-Sleep -Seconds $PollSeconds
}
