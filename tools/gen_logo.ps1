$ErrorActionPreference = 'Stop'
Add-Type -AssemblyName System.Drawing

$root = 'E:\workspace\direct-SaoMa'
$artDir = Join-Path $root 'art'
$resDir = Join-Path $root 'app\src\main\res'
New-Item -ItemType Directory -Force -Path $artDir | Out-Null

$cjk = @{
    sao = [string][char]0x626B   # 扫
    ma  = [string][char]0x7801   # 码
    bang = [string][char]0xFF01  # ！
}
$utf8NoBom = New-Object System.Text.UTF8Encoding($false)

function Get-Family {
    param([string[]]$candidates)
    $installed = (New-Object System.Drawing.Text.InstalledFontCollection).Families | ForEach-Object { $_.Name }
    foreach ($c in $candidates) {
        if ($installed -contains $c) { return [System.Drawing.FontFamily]::new($c) }
    }
    throw 'no suitable CJK font found'
}

$script:family = Get-Family @('Noto Sans SC Black','Noto Sans SC','Microsoft YaHei UI','微软雅黑','黑体')
$script:boldStyle = -not ($script:family.Name -like '*Black*')
Write-Output ('font=' + $script:family.Name + ' bold=' + $script:boldStyle)

function New-GlyphPath {
    param([string]$ch, [single]$em)
    $p = [System.Drawing.Drawing2D.GraphicsPath]::new()
    $style = [System.Drawing.FontStyle]::Regular
    if ($script:boldStyle) { $style = [System.Drawing.FontStyle]::Bold }
    $p.AddString($ch, $script:family, [int]$style, $em, [System.Drawing.PointF]::new(0, 0), [System.Drawing.StringFormat]::GenericTypographic)
    return $p
}

function Move-Path {
    param([System.Drawing.Drawing2D.GraphicsPath]$src, [single]$dx, [single]$dy)
    $c = [System.Drawing.Drawing2D.GraphicsPath]$src.Clone()
    $m = [System.Drawing.Drawing2D.Matrix]::new()
    $m.Translate($dx, $dy)
    $c.Transform($m)
    $m.Dispose()
    return $c
}

function Get-ItemsBounds {
    param($items)
    $minX = [double]::MaxValue; $minY = [double]::MaxValue; $maxX = [double]::MinValue; $maxY = [double]::MinValue
    foreach ($it in $items) {
        $b = $it.path.GetBounds()
        if ($b.X -lt $minX) { $minX = $b.X }
        if ($b.Y -lt $minY) { $minY = $b.Y }
        if (($b.X + $b.Width) -gt $maxX) { $maxX = $b.X + $b.Width }
        if (($b.Y + $b.Height) -gt $maxY) { $maxY = $b.Y + $b.Height }
    }
    return @{ x = $minX; y = $minY; w = ($maxX - $minX); h = ($maxY - $minY) }
}

function Build-Row {
    param([single]$em, [single]$gap)
    $items = @(
        @{ ch = $cjk['sao']; color = 'W' },
        @{ ch = $cjk['bang']; color = 'O' },
        @{ ch = $cjk['ma']; color = 'W' },
        @{ ch = $cjk['bang']; color = 'O' }
    )
    $cursor = 0.0
    $out = @()
    foreach ($it in $items) {
        $g = New-GlyphPath $it.ch $em
        $b = $g.GetBounds()
        $moved = Move-Path $g ($cursor - $b.X) 0
        $out += @{ path = $moved; color = $it.color }
        $cursor += $b.Width + $gap
    }
    return $out
}

function Build-TwoByTwo {
    param([single]$em, [single]$gap, [single]$rowGap)
    $rows = @(
        @( @{ ch = $cjk['sao']; color = 'W' }, @{ ch = $cjk['bang']; color = 'O' } ),
        @( @{ ch = $cjk['ma']; color = 'W' }, @{ ch = $cjk['bang']; color = 'O' } )
    )
    $rowItems = @()
    foreach ($row in $rows) {
        $cursor = 0.0
        $rowOut = @()
        foreach ($it in $row) {
            $g = New-GlyphPath $it.ch $em
            $b = $g.GetBounds()
            $rowOut += @{ path = (Move-Path $g ($cursor - $b.X) 0); color = $it.color }
            $cursor += $b.Width + $gap
        }
        $rowItems += ,@($rowOut)
    }
    # center each row at x = 0, stack rows with rowGap
    $cursorY = 0.0
    $out = @()
    foreach ($row in $rowItems) {
        $rb = Get-ItemsBounds $row
        $shiftX = -($rb.x + $rb.w / 2.0)
        $shiftY = $cursorY - $rb.y
        foreach ($it in $row) {
            $out += @{ path = (Move-Path $it.path $shiftX $shiftY); color = $it.color }
        }
        $cursorY += $rb.h + $rowGap
    }
    return $out
}

function Scale-ToBox {
    param($items, [double]$boxW, [double]$boxH, [double]$cx, [double]$cy, [double]$shearX = 0.0)
    $b = Get-ItemsBounds $items
    $s = [Math]::Min($boxW / $b.w, $boxH / $b.h)
    $midX = $b.x + $b.w / 2.0
    $midY = $b.y + $b.h / 2.0
    $tx = $cx - $s * $midX - $shearX * $s * $midY
    $ty = $cy - $s * $midY
    $out = @()
    foreach ($it in $items) {
        $p = [System.Drawing.Drawing2D.GraphicsPath]$it.path.Clone()
        $m = [System.Drawing.Drawing2D.Matrix]::new([single]$s, [single]0, [single]($shearX * $s), [single]$s, [single]$tx, [single]$ty)
        $p.Transform($m)
        $m.Dispose()
        $out += @{ path = $p; color = $it.color }
    }
    return @{ items = $out; scale = $s }
}

function Get-SvgData {
    param([System.Drawing.Drawing2D.GraphicsPath]$p)
    $pts = $p.PathPoints
    $types = $p.PathTypes
    $sb = New-Object System.Text.StringBuilder
    $i = 0
    while ($i -lt $pts.Length) {
        $t = $types[$i] -band 7
        $closed = (($types[$i] -band 0x80) -ne 0)
        if ($t -eq 0) {
            [void]$sb.Append(('M{0:0.##} {1:0.##}' -f $pts[$i].X, $pts[$i].Y))
        } elseif ($t -eq 1) {
            [void]$sb.Append(('L{0:0.##} {1:0.##}' -f $pts[$i].X, $pts[$i].Y))
        } elseif ($t -eq 3) {
            [void]$sb.Append(('C{0:0.##} {1:0.##} {2:0.##} {3:0.##} {4:0.##} {5:0.##}' -f $pts[$i].X, $pts[$i].Y, $pts[$i+1].X, $pts[$i+1].Y, $pts[$i+2].X, $pts[$i+2].Y))
            $i += 2
        }
        if ($closed) { [void]$sb.Append('Z') }
        $i++
    }
    return $sb.ToString()
}

function Get-HighlightPolygon {
    param([System.Drawing.Drawing2D.GraphicsPath]$p, [double]$bandHalfW, [double]$bandHalfH, [double]$deg, [double]$cyFrac)
    $b = $p.GetBounds()
    $cx = $b.X + $b.Width / 2.0
    $cy = $b.Y + $b.Height * $cyFrac
    $theta = $deg * [Math]::PI / 180.0
    $cos = [Math]::Cos($theta)
    $sin = [Math]::Sin($theta)
    $pts = @()
    foreach ($corner in @(@(-$bandHalfW, -$bandHalfH), @($bandHalfW, -$bandHalfH), @($bandHalfW, $bandHalfH), @(-$bandHalfW, $bandHalfH))) {
        $x = $corner[0]; $y = $corner[1]
        $rx = $x * $cos - $y * $sin + $cx
        $ry = $x * $sin + $y * $cos + $cy
        $pts += [System.Drawing.PointF]::new([single]$rx, [single]$ry)
    }
    return $pts
}

# ------------------------------------------------------------------ 512 logo (art)
$shear = -0.105   # 约 -6 度前倾（x' = x + shear*y）
$rowEm = 300.0
$row = @(Build-Row $rowEm 8.0)
$placed = Scale-ToBox $row 420.0 250.0 256.0 256.0 $shear
$logoScaled = @($placed.items)
Write-Output ('logo glyphs=' + $logoScaled.Count + ' scale=' + [Math]::Round($placed.scale, 3))

$colorW = [System.Drawing.ColorTranslator]::FromHtml('#F5F7FA')
$colorO = [System.Drawing.ColorTranslator]::FromHtml('#FF5A1F')
$bg1 = [System.Drawing.ColorTranslator]::FromHtml('#0B1020')
$bg2 = [System.Drawing.ColorTranslator]::FromHtml('#1A2233')
$inkDeep = [System.Drawing.ColorTranslator]::FromHtml('#0B1020')

function Draw-Logo {
    param([System.Drawing.Graphics]$g, [double]$size)
    $g.SmoothingMode = [System.Drawing.Drawing2D.SmoothingMode]::AntiAlias
    $g.InterpolationMode = [System.Drawing.Drawing2D.InterpolationMode]::HighQualityBicubic
    $g.PixelOffsetMode = [System.Drawing.Drawing2D.PixelOffsetMode]::HighQuality
    $g.CompositingQuality = [System.Drawing.Drawing2D.CompositingQuality]::HighQuality
    $g.ScaleTransform([single]($size / 512.0), [single]($size / 512.0))

    # 背景圆角方块 + 渐变
    $r = 112.0
    $bgPath = [System.Drawing.Drawing2D.GraphicsPath]::new()
    $bgPath.AddArc([single]0, [single]0, [single]($r * 2), [single]($r * 2), [single]180, [single]90)
    $bgPath.AddArc([single](512 - $r * 2), [single]0, [single]($r * 2), [single]($r * 2), [single]270, [single]90)
    $bgPath.AddArc([single](512 - $r * 2), [single](512 - $r * 2), [single]($r * 2), [single]($r * 2), [single]0, [single]90)
    $bgPath.AddArc([single]0, [single](512 - $r * 2), [single]($r * 2), [single]($r * 2), [single]90, [single]90)
    $bgPath.CloseFigure()
    $lg = [System.Drawing.Drawing2D.LinearGradientBrush]::new([System.Drawing.PointF]::new(0, 0), [System.Drawing.PointF]::new(512, 512), $bg1, $bg2)
    $g.FillPath($lg, $bgPath)
    $lg.Dispose()

    $strokeW = 9.0
    foreach ($it in $logoScaled) {
        $col = $colorO
        if ($it.color -eq 'W') { $col = $colorW }
        $brush = [System.Drawing.SolidBrush]::new($col)
        $g.FillPath($brush, $it.path)
        $brush.Dispose()
        $pen = [System.Drawing.Pen]::new($col, [single]$strokeW)
        $pen.LineJoin = [System.Drawing.Drawing2D.LineJoin]::Round
        $g.DrawPath($pen, $it.path)
        $pen.Dispose()
        if ($it.color -eq 'O') {
            $poly = Get-HighlightPolygon $it.path 140.0 6.0 -32.0 0.34
            $st = $g.Save()
            $g.SetClip($it.path)
            $hb = [System.Drawing.SolidBrush]::new([System.Drawing.Color]::FromArgb(78, 255, 255, 255))
            $g.FillPolygon($hb, [System.Drawing.PointF[]]$poly)
            $hb.Dispose()
            $g.Restore($st)
        }
    }
}

function Save-LogoPng {
    param([int]$size, [string]$path)
    $bmp = [System.Drawing.Bitmap]::new($size, $size, [System.Drawing.Imaging.PixelFormat]::Format32bppArgb)
    $g = [System.Drawing.Graphics]::FromImage($bmp)
    $g.Clear([System.Drawing.Color]::Transparent)
    Draw-Logo $g $size
    $g.Dispose()
    $bmp.Save($path, [System.Drawing.Imaging.ImageFormat]::Png)
    $bmp.Dispose()
}

Save-LogoPng 512 (Join-Path $artDir 'logo-512.png')
Save-LogoPng 192 (Join-Path $artDir 'logo-192.png')
Save-LogoPng 96  (Join-Path $artDir 'logo-96.png')
Save-LogoPng 48  (Join-Path $artDir 'logo-48.png')

# ------------------------------------------------------------------ art/logo.svg
$svg = New-Object System.Text.StringBuilder
[void]$svg.AppendLine('<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 512 512" width="512" height="512">')
[void]$svg.AppendLine('  <title>扫！码！ logo</title>')
[void]$svg.AppendLine('  <defs>')
[void]$svg.AppendLine('    <linearGradient id="bg" x1="0" y1="0" x2="1" y2="1">')
[void]$svg.AppendLine('      <stop offset="0" stop-color="#0B1020"/>')
[void]$svg.AppendLine('      <stop offset="1" stop-color="#1A2233"/>')
[void]$svg.AppendLine('    </linearGradient>')
$clipIdx = 0
$clipDefs = @()
$clipNames = @()
foreach ($it in $logoScaled) {
    if ($it.color -eq 'O') {
        $clipIdx++
        $clipNames += ('hl' + $clipIdx)
        $d = Get-SvgData $it.path
        $clipDefs += ('    <clipPath id="hl' + $clipIdx + '"><path d="' + $d + '"/></clipPath>')
    } else {
        $clipNames += ''
    }
}
foreach ($cd in $clipDefs) { [void]$svg.AppendLine($cd) }
[void]$svg.AppendLine('  </defs>')
[void]$svg.AppendLine('  <rect x="0" y="0" width="512" height="512" rx="112" fill="url(#bg)"/>')
$idx = 0
foreach ($it in $logoScaled) {
    $fill = '#F5F7FA'
    if ($it.color -eq 'O') { $fill = '#FF5A1F' }
    $d = Get-SvgData $it.path
    [void]$svg.AppendLine('  <path d="' + $d + '" fill="' + $fill + '" stroke="' + $fill + '" stroke-width="9" stroke-linejoin="round"/>')
    if ($it.color -eq 'O') {
        $cn = $clipNames[$idx]
        $poly = Get-HighlightPolygon $it.path 140.0 6.0 -32.0 0.34
        $ptsTxt = ($poly | ForEach-Object { ('{0:0.##},{1:0.##}' -f $_.X, $_.Y) }) -join ' '
        [void]$svg.AppendLine('  <g clip-path="url(#' + $cn + ')"><polygon points="' + $ptsTxt + '" fill="#ffffff" fill-opacity="0.30"/></g>')
    }
    $idx++
}
[void]$svg.AppendLine('</svg>')
[System.IO.File]::WriteAllText((Join-Path $artDir 'logo.svg'), $svg.ToString(), $utf8NoBom)

# ------------------------------------------------------------------ Android vector drawables
function New-VectorXml {
    param($items, [string]$white, [string]$orange, [double]$strokeW, [int]$vw, [int]$vh, [bool]$mono = $false)
    $sb = New-Object System.Text.StringBuilder
    [void]$sb.AppendLine('<?xml version="1.0" encoding="utf-8"?>')
    [void]$sb.AppendLine('<vector xmlns:android="http://schemas.android.com/apk/res/android"')
    [void]$sb.AppendLine('    android:width="' + $vw + 'dp"')
    [void]$sb.AppendLine('    android:height="' + $vh + 'dp"')
    [void]$sb.AppendLine('    android:viewportWidth="' + $vw + '"')
    [void]$sb.AppendLine('    android:viewportHeight="' + $vh + '">')
    foreach ($it in $items) {
        $d = Get-SvgData $it.path
        $col = $white
        if ((-not $mono) -and $it.color -eq 'O') { $col = $orange }
        [void]$sb.AppendLine('    <path')
        [void]$sb.AppendLine('        android:fillColor="' + $col + '"')
        [void]$sb.AppendLine('        android:strokeColor="' + $col + '"')
        [void]$sb.AppendLine('        android:strokeWidth="' + ('{0:0.##}' -f $strokeW) + '"')
        [void]$sb.AppendLine('        android:strokeLineJoin="round"')
        [void]$sb.AppendLine('        android:pathData="' + $d + '" />')
    }
    [void]$sb.AppendLine('</vector>')
    return $sb.ToString()
}

# 自适应图标前景：2x2 紧凑排布（扫！/ 码！），遵守 66dp 安全圆，中心 (54,54)
$two = @(Build-TwoByTwo 300.0 8.0 14.0)
$safe = Scale-ToBox $two 46.0 46.0 54.0 54.0 -0.105
Write-Output ('adaptive fg glyphs=' + @($safe.items).Count + ' scale=' + [Math]::Round($safe.scale, 4))

$fgXml = New-VectorXml @($safe.items) '#FFF5F7FA' '#FFFF5A1F' 1.5 108 108 $false
[System.IO.File]::WriteAllText((Join-Path $resDir 'drawable\ic_launcher_foreground.xml'), $fgXml, $utf8NoBom)
$monoXml = New-VectorXml @($safe.items) '#FFFFFFFF' '#FFFFFFFF' 1.5 108 108 $true
[System.IO.File]::WriteAllText((Join-Path $resDir 'drawable\ic_launcher_monochrome.xml'), $monoXml, $utf8NoBom)

# 品牌标（关于页）：512 viewport 圆角深蓝底 + 字形，自包含，浅/深主题下均可读
$tile = New-Object System.Text.StringBuilder
[void]$tile.AppendLine('<?xml version="1.0" encoding="utf-8"?>')
[void]$tile.AppendLine('<vector xmlns:android="http://schemas.android.com/apk/res/android"')
[void]$tile.AppendLine('    xmlns:aapt="http://schemas.android.com/aapt"')
[void]$tile.AppendLine('    android:width="512dp"')
[void]$tile.AppendLine('    android:height="512dp"')
[void]$tile.AppendLine('    android:viewportWidth="512"')
[void]$tile.AppendLine('    android:viewportHeight="512">')
[void]$tile.AppendLine('    <path android:pathData="M112,0 H400 A112,112 0 0 1 512,112 V400 A112,112 0 0 1 400,512 H112 A112,112 0 0 1 0,400 V112 A112,112 0 0 1 112,0 Z">')
[void]$tile.AppendLine('        <aapt:attr name="android:fillColor">')
[void]$tile.AppendLine('            <gradient android:type="linear" android:startX="0" android:startY="0" android:endX="512" android:endY="512">')
[void]$tile.AppendLine('                <item android:color="#FF0B1020" android:offset="0"/>')
[void]$tile.AppendLine('                <item android:color="#FF1A2233" android:offset="1"/>')
[void]$tile.AppendLine('            </gradient>')
[void]$tile.AppendLine('        </aapt:attr>')
[void]$tile.AppendLine('    </path>')
foreach ($it in $logoScaled) {
    $d = Get-SvgData $it.path
    $col = '#FFF5F7FA'
    if ($it.color -eq 'O') { $col = '#FFFF5A1F' }
    [void]$tile.AppendLine('    <path')
    [void]$tile.AppendLine('        android:fillColor="' + $col + '"')
    [void]$tile.AppendLine('        android:strokeColor="' + $col + '"')
    [void]$tile.AppendLine('        android:strokeWidth="9"')
    [void]$tile.AppendLine('        android:strokeLineJoin="round"')
    [void]$tile.AppendLine('        android:pathData="' + $d + '" />')
}
[void]$tile.AppendLine('</vector>')
[System.IO.File]::WriteAllText((Join-Path $resDir 'drawable\ic_brand_logo.xml'), $tile.ToString(), $utf8NoBom)

# 通知小图标：单色「扫」，24dp
$sao = New-GlyphPath $cjk['sao'] 300.0
$saoBox = Scale-ToBox @(@{ path = $sao; color = 'W' }) 19.0 19.0 12.0 12.0 0.0
$statXml = New-VectorXml @($saoBox.items) '#FFFFFFFF' '#FFFFFFFF' 0.6 24 24 $true
[System.IO.File]::WriteAllText((Join-Path $resDir 'drawable\ic_stat_saoma.xml'), $statXml, $utf8NoBom)

Write-Output 'done'
