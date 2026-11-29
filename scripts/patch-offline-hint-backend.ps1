$ai = 'G:\北大青鸟\微服务代码2\ai-agent-platform'

# ---------- 1) 后端：区分「连接不上 trip」和「账号密码错」 ----------
$offlineCls = @'
package com.kawa.ai.trip;

/**
 * trip 那套服务连不上（容器没起 / 网关不通）。
 *
 * <p>和「账号密码错误」区分开：这个异常要告诉用户去启动 Docker，
 * 而不是让人反复试密码。
 */
public class TripOfflineException extends RuntimeException {

    public TripOfflineException(String message, Throwable cause) {
        super(message, cause);
    }
}
'@
[System.IO.File]::WriteAllText("$ai\src\main\java\com\kawa\ai\trip\TripOfflineException.java", $offlineCls, (New-Object System.Text.UTF8Encoding($false)))
Write-Output "新增 TripOfflineException"

# ---------- 2) TripApiClient：连接异常抛离线 ----------
$p = "$ai\src\main\java\com\kawa\ai\trip\TripApiClient.java"
$c = [System.IO.File]::ReadAllText($p, [System.Text.Encoding]::UTF8)
$old = @'
        } catch (Exception e) {
            log.warn("trip 登录失败 {}: {}", username, e.getMessage());
            return null;
        }
    }
'@
$new = @'
        } catch (org.springframework.web.client.ResourceAccessException e) {
            // 连不上网关/服务没起：不能当成密码错误
            log.warn("trip 服务不可达 {}: {}", username, e.getMessage());
            throw new TripOfflineException("服务器离线", e);
        } catch (Exception e) {
            log.warn("trip 登录失败 {}: {}", username, e.getMessage());
            return null;
        }
    }
'@
if ($c.Contains($old)) {
    $c = $c.Replace($old, $new)
    [System.IO.File]::WriteAllText($p, $c, (New-Object System.Text.UTF8Encoding($false)))
    Write-Output "TripApiClient 已区分离线"
} else {
    Write-Output "TripApiClient 锚点未匹配"
}

# ---------- 3) AuthController：离线返回 503 + 明确文案 ----------
$p2 = "$ai\src\main\java\com\kawa\ai\web\AuthController.java"
$c2 = [System.IO.File]::ReadAllText($p2, [System.Text.Encoding]::UTF8)
$old2 = @'
    public ResponseEntity<String> login(@RequestParam String username, @RequestParam String password) {
        AuthUser user = authService.login(username, password);
'@
$new2 = @'
    public ResponseEntity<String> login(@RequestParam String username, @RequestParam String password) {
        AuthUser user;
        try {
            user = authService.login(username, password);
        } catch (com.kawa.ai.trip.TripOfflineException offline) {
            // 前端据此提示「服务器离线，先去 Docker 启动」
            return ResponseEntity.status(503)
                    .body("{\"code\":503,\"msg\":\"服务器离线，请先启动 Docker 服务（docker compose up -d）\",\"data\":null}");
        }
'@
if ($c2.Contains($old2)) {
    $c2 = $c2.Replace($old2, $new2)
    [System.IO.File]::WriteAllText($p2, $c2, (New-Object System.Text.UTF8Encoding($false)))
    Write-Output "AuthController 已返回 503"
} else {
    Write-Output "AuthController 锚点未匹配"
}
