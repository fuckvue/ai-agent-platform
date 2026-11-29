# 运营端接入真实登录：token 头、首页守卫、退出入口
$w = "G:\北大青鸟\微服务代码2\trip_cloud_52\trip-mgr-website-82\src\main\webapp"

# 1) common.js 使用 cookie 里的真实 token
$p = "$w\js\vue\common.js"
$c = [System.IO.File]::ReadAllText($p, [System.Text.Encoding]::UTF8)
$old = 'xhr.setRequestHeader("token", "token");'
$new = 'xhr.setRequestHeader("token", (window.Cookies && Cookies.get("token")) || "token");'
if ($c.Contains($old)) {
    $c = $c.Replace($old, $new)
    [System.IO.File]::WriteAllText($p, $c, (New-Object System.Text.UTF8Encoding($false)))
    Write-Output "common.js token 已改为读取 cookie"
}

# 2) index.html：未登录跳登录页 + 顶部退出
$idx = "$w\index.html"
$h = [System.IO.File]::ReadAllText($idx, [System.Text.Encoding]::UTF8)

$guard = @'
<body>
    <script>
        (function () {
            var t = (window.Cookies && Cookies.get('token')) || '';
            if (!t || t === 'token') { location.replace('/login.html'); }
        })();
    </script>
'@
if ($h -notmatch 'location.replace\(.\/login.html') {
    $h = $h.Replace('<body>', $guard)
    Write-Output "index.html 已加登录守卫"
}

if ($h -notmatch 'mgrLogout') {
    $h = $h.Replace('<i class="icon-user"></i>', '<i class="icon-user"></i> <span id="mgrUser" style="font-size:12px"></span> <a href="javascript:;" id="mgrLogout" style="font-size:12px;color:#ff9d00">退出</a>')
    Write-Output "index.html 已加用户名/退出"
}

if ($h -notmatch 'mgr-logout-script') {
    $logout = @'
    <script id="mgr-logout-script">
        $(function () {
            try {
                var u = Cookies.get('user');
                if (u) { u = JSON.parse(u); if (u && u.nickname) { $('#mgrUser').text(u.nickname); } }
            } catch (e) {}
            $('#mgrLogout').on('click', function () {
                Cookies.remove('token');
                Cookies.remove('user');
                location.replace('/login.html');
            });
        });
    </script>
</body>
'@
    $h = $h.Replace('</body>', $logout)
    Write-Output "index.html 已加退出脚本"
}

[System.IO.File]::WriteAllText($idx, $h, (New-Object System.Text.UTF8Encoding($false)))

# 3) js-cookie 是否引入
$hasCookie = ([regex]::Matches($h, 'js\.cookie').Count)
Write-Output ("index.html 引入 js-cookie 次数: " + $hasCookie)
