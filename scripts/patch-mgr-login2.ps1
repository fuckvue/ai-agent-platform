# 运营端登录守卫与退出（改用原生 document.cookie，不依赖 js-cookie）
$w = "G:\北大青鸟\微服务代码2\trip_cloud_52\trip-mgr-website-82\src\main\webapp"
$idx = "$w\index.html"
$h = [System.IO.File]::ReadAllText($idx, [System.Text.Encoding]::UTF8)

$guard = @'
<body>
    <script>
        // 未登录直接去登录页；token 存在 cookie 里（由 /login.html 写入）
        (function () {
            var m = document.cookie.match(/(^|;\s*)token=([^;]*)/);
            var t = m ? decodeURIComponent(m[2]) : '';
            if (!t || t === 'token') { location.replace('/login.html'); }
        })();
    </script>
'@

# 用新守卫替换旧守卫（旧版依赖 Cookies 库）
$h = [regex]::Replace($h, '(?s)<body>\s*<script>\s*\(function \(\) \{.*?location\.replace\(./login\.html.\);.*?\}\)\(\);\s*</script>', $guard.TrimEnd())
if ($h -notmatch 'location\.replace\(./login\.html.\)') {
    $h = $h.Replace('<body>', $guard)
}

$logout = @'
    <script>
        $(function () {
            try {
                var m = document.cookie.match(/(^|;\s*)user=([^;]*)/);
                if (m) {
                    var u = JSON.parse(decodeURIComponent(m[2]));
                    if (u && u.nickname) { $('#mgrUser').text(u.nickname); }
                }
            } catch (e) {}
            $('#mgrLogout').on('click', function () {
                document.cookie = 'token=;path=/;expires=Thu, 01 Jan 1970 00:00:00 GMT';
                document.cookie = 'user=;path=/;expires=Thu, 01 Jan 1970 00:00:00 GMT';
                location.replace('/login.html');
            });
        });
    </script>
</body>
'@
$h = [regex]::Replace($h, '(?s)<script id="mgr-logout-script">.*?</script>\s*</body>', '')
if ($h -notmatch 'mgrLogout.*on\(') {
    $h = $h.Replace('</body>', $logout)
}

[System.IO.File]::WriteAllText($idx, $h, (New-Object System.Text.UTF8Encoding($false)))
Write-Output "index.html 已更新守卫与退出"
Write-Output ("守卫使用 document.cookie: " + ($h -match 'document\.cookie\.match'))
