$w = "G:\北大青鸟\微服务代码2\trip_cloud_52\trip-mgr-website-82\src\main\webapp"

# 1) 模板：用 avatarSrc
$hPath = "$w\views\system\profile.html"
$h = [System.IO.File]::ReadAllText($hPath, [System.Text.Encoding]::UTF8)
$oldImg = '<img class="pf-avatar-current" :src="form.headImgUrl || defaultAvatar"/>'
$newImg = '<img class="pf-avatar-current" :src="avatarSrc" @error="avatarError"/>'
if ($h.Contains($oldImg)) {
    $h = $h.Replace($oldImg, $newImg)
    [System.IO.File]::WriteAllText($hPath, $h, (New-Object System.Text.UTF8Encoding($false)))
    Write-Output "profile.html 头像改用 avatarSrc"
}

# 2) JS：avatarSrc 计算属性 + avatarError
$jPath = "$w\js\vue\system\profile.js"
$j = [System.IO.File]::ReadAllText($jPath, [System.Text.Encoding]::UTF8)

$computed = @'
    computed: {
        // 头像地址兜底：库里可能是 /images/default.jpg 这种不存在的路径
        avatarSrc: function () {
            var a = this.form.headImgUrl || '';
            if (!a || a === '/images/default.jpg') { return this.defaultAvatar; }
            return a;
        },
        isAdmin: function () {
'@

$methods = @'
        avatarError: function (e) {
            e.target.src = this.defaultAvatar;
            e.target.onerror = null;
        },
        loadProfile: function () {
'@

if ($j -notmatch 'avatarSrc') {
    $j = $j.Replace("    computed: {`r`n        isAdmin: function () {", $computed.TrimEnd())
    $j = $j.Replace("    computed: {`n        isAdmin: function () {", $computed.TrimEnd())
    Write-Output "computed 已加 avatarSrc"
}
if ($j -notmatch 'avatarError') {
    $j = $j.Replace("        loadProfile: function () {", $methods.TrimEnd())
    Write-Output "methods 已加 avatarError"
}

[System.IO.File]::WriteAllText($jPath, $j, (New-Object System.Text.UTF8Encoding($false)))
Write-Output ("avatarSrc: " + ($j -match 'avatarSrc'))
Write-Output ("avatarError: " + ($j -match 'avatarError'))
