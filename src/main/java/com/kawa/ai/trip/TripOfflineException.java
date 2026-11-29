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