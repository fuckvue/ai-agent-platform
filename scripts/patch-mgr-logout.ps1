$mgr = 'G:\北大青鸟\微服务代码2\trip_cloud_52\trip-mgr-website-82\src\main\webapp'

# ---------- 1) profile.js：登出改用原生 cookie（页面没引 js-cookie） ----------
$p = "$mgr\js\vue\system\profile.js"
$c = [System.IO.File]::ReadAllText($p, [System.Text.Encoding]::UTF8)
$old = @'
        logout: function () {
            try {
                Cookies.remove('token');
                Cookies.remove('user');
            } catch (e) {}
            top.location.href = '/login.html';
        }
'@
$new = @'
        logout: function () {
            // 这个页面没引 js-cookie，直接用过期的 document.cookie 清掉
            document.cookie = 'token=;path=/;expires=Thu, 01 Jan 1970 00:00:00 GMT';
            document.cookie = 'user=;path=/;expires=Thu, 01 Jan 1970 00:00:00 GMT';
            top.location.href = '/login.html';
        }
'@
if ($c.Contains($old)) {
    $c = $c.Replace($old, $new)
    [System.IO.File]::WriteAllText($p, $c, (New-Object System.Text.UTF8Encoding($false)))
    Write-Output "profile.js logout 已改"
} else {
    Write-Output "profile.js 锚点未匹配"
}

# ---------- 2) index.html 守卫：token 失效时清 cookie 回登录页 ----------
$idx = "$mgr\index.html"
$h = [System.IO.File]::ReadAllText($idx, [System.Text.Encoding]::UTF8)
$oldGuard = @'
        (function () {
            var m = document.cookie.match(/(^|;\s*)token=([^;]*)/);
            var t = m ? decodeURIComponent(m[2]) : '';
            if (!t || t === 'token') { location.replace('/login.html'); }
        })();
'@
$newGuard = @'
        (function () {
            var m = document.cookie.match(/(^|;\s*)token=([^;]*)/);
            var t = m ? decodeURIComponent(m[2]) : '';
            if (!t || t === 'token') { location.replace('/login.html'); return; }
            // 本地有 cookie 不代表服务端还认（改密、退出、过期都会让会话失效）
            fetch('http://localhost:9999/users/user/profile', {headers: {token: t}})
                .then(function (r) { return r.json(); })
                .then(function (d) {
                    if (!d || d.code !== 200) {
                        document.cookie = 'token=;path=/;expires=Thu, 01 Jan 1970 00:00:00 GMT';
                        document.cookie = 'user=;path=/;expires=Thu, 01 Jan 1970 00:00:00 GMT';
                        location.replace('/login.html');
                    }
                })
                .catch(function () { /* 后端没起时不拦，交给页面自己的错误提示 */ });
        })();
'@
if ($h.Contains($oldGuard)) {
    $h = $h.Replace($oldGuard, $newGuard)
    [System.IO.File]::WriteAllText($idx, $h, (New-Object System.Text.UTF8Encoding($false)))
    Write-Output "index.html 守卫已加会话校验"
} else {
    Write-Output "index.html 守卫锚点未匹配"
}
