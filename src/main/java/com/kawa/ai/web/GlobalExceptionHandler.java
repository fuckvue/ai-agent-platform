package com.kawa.ai.web;

import com.kawa.ai.utils.R;
import lombok.extern.slf4j.Slf4j;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.multipart.MaxUploadSizeExceededException;
import org.springframework.web.multipart.MultipartException;
import org.springframework.web.multipart.support.MissingServletRequestPartException;

/**
 * 全局异常处理：把异常统一收敛成 {@link R}，避免 500 堆栈直接吐给调用方。
 */
@Slf4j
@RestControllerAdvice
public class GlobalExceptionHandler {

    /** 参数问题：调用方改请求即可 */
    @ExceptionHandler({IllegalArgumentException.class, MaxUploadSizeExceededException.class,
            MissingServletRequestPartException.class, MissingServletRequestParameterException.class,
            HttpMessageNotReadableException.class, MultipartException.class})
    public R<Void> handleBadRequest(Exception e) {
        log.warn("请求参数异常: {}", e.getMessage());
        String msg;
        if (e instanceof MaxUploadSizeExceededException) {
            msg = "文件过大，单个文件不能超过 30MB";
        } else if (e instanceof MissingServletRequestPartException) {
            msg = "缺少文件参数 file";
        } else if (e instanceof MultipartException) {
            msg = "请用 multipart/form-data 上传，字段名 file";
        } else if (e instanceof MissingServletRequestParameterException) {
            msg = "缺少必要参数：" + ((MissingServletRequestParameterException) e).getParameterName();
        } else if (e instanceof HttpMessageNotReadableException) {
            msg = "请求体格式不正确，应为合法的 JSON";
        } else {
            msg = e.getMessage();
        }
        return R.error(R.CODE_ERROR_PARAM, msg);
    }

    /** 业务处理失败（解析失败、状态不对）：提示可读原因 */
    @ExceptionHandler(IllegalStateException.class)
    public R<Void> handleIllegalState(IllegalStateException e) {
        log.warn("业务处理失败: {}", e.getMessage());
        return R.error(R.CODE_ERROR, e.getMessage());
    }

    /** 兜底：记完整堆栈，只把安全信息回给调用方 */
    @ExceptionHandler(Exception.class)
    public R<Void> handleUnexpected(Exception e) {
        log.error("未处理异常", e);
        return R.error(R.CODE_ERROR, "服务内部错误，请稍后重试");
    }
}
