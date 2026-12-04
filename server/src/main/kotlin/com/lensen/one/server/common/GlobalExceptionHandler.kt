package com.lensen.one.server.common

import org.slf4j.LoggerFactory
import org.springframework.dao.DataIntegrityViolationException
import org.springframework.http.ResponseEntity
import org.springframework.http.converter.HttpMessageNotReadableException
import org.springframework.security.access.AccessDeniedException
import org.springframework.validation.BindException
import org.springframework.validation.FieldError
import org.springframework.web.bind.MethodArgumentNotValidException
import org.springframework.web.bind.annotation.ExceptionHandler
import org.springframework.web.bind.annotation.RestControllerAdvice
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException
import org.springframework.web.multipart.MaxUploadSizeExceededException
import org.springframework.web.context.request.async.AsyncRequestNotUsableException
import org.springframework.web.servlet.resource.NoResourceFoundException

/**
 * 全局异常处理：对外只暴露业务错误码与提示，绝不泄漏堆栈、SQL、内部路径。
 */
@RestControllerAdvice
class GlobalExceptionHandler {

    private val log = LoggerFactory.getLogger(GlobalExceptionHandler::class.java)

    @ExceptionHandler(ApiException::class)
    fun handleApi(e: ApiException): ResponseEntity<ApiResponse<Unit>> = of(e.errorCode, e.message)

    @ExceptionHandler(AccessDeniedException::class)
    fun handleAccessDenied(e: AccessDeniedException): ResponseEntity<ApiResponse<Unit>> =
        of(ErrorCode.FORBIDDEN)

    @ExceptionHandler(MethodArgumentNotValidException::class, BindException::class)
    fun handleValidation(e: Exception): ResponseEntity<ApiResponse<Unit>> {
        val fe: FieldError? = when (e) {
            is MethodArgumentNotValidException -> e.bindingResult.fieldError
            is BindException -> e.bindingResult.fieldError
            else -> null
        }
        val msg = fe?.defaultMessage ?: ErrorCode.BAD_REQUEST.message
        return of(ErrorCode.BAD_REQUEST, msg)
    }

    @ExceptionHandler(HttpMessageNotReadableException::class)
    fun handleUnreadable(e: HttpMessageNotReadableException): ResponseEntity<ApiResponse<Unit>> =
        of(ErrorCode.BAD_REQUEST, "请求体格式错误")

    @ExceptionHandler(MethodArgumentTypeMismatchException::class)
    fun handleTypeMismatch(e: MethodArgumentTypeMismatchException): ResponseEntity<ApiResponse<Unit>> =
        of(ErrorCode.BAD_REQUEST, "参数类型不正确")

    @ExceptionHandler(NoResourceFoundException::class)
    fun handleNoResource(e: NoResourceFoundException): ResponseEntity<ApiResponse<Unit>> =
        of(ErrorCode.NOT_FOUND)

    @ExceptionHandler(MaxUploadSizeExceededException::class)
    fun handleUploadTooLarge(e: MaxUploadSizeExceededException): ResponseEntity<ApiResponse<Unit>> =
        of(ErrorCode.BAD_REQUEST, "图片不能超过 5MB")

    @ExceptionHandler(DataIntegrityViolationException::class)
    fun handleIntegrity(e: DataIntegrityViolationException): ResponseEntity<ApiResponse<Unit>> {
        log.warn("数据完整性冲突: {}", e.message)
        return of(ErrorCode.BAD_REQUEST, "数据约束冲突，请检查输入")
    }

    /**
     * 对端已经断开、响应写不出去了（典型的是长连接那边的 App 掉线）：没有什么可返回的，
     * 也不是服务端的错，不记日志，更不要走下面的「未处理异常」
     */
    @ExceptionHandler(AsyncRequestNotUsableException::class)
    fun handleClientGone(e: AsyncRequestNotUsableException) {
        log.debug("对端已断开: {}", e.message)
    }

    @ExceptionHandler(Exception::class)
    fun handleUnknown(e: Exception): ResponseEntity<ApiResponse<Unit>> {
        log.error("未处理异常", e)
        return of(ErrorCode.SYSTEM_ERROR)
    }

    private fun of(code: ErrorCode, message: String? = null): ResponseEntity<ApiResponse<Unit>> =
        ResponseEntity.status(code.status).body(ApiResponse(code.code, message ?: code.message, null))
}
