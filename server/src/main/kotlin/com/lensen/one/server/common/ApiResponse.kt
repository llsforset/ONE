package com.lensen.one.server.common

/** 统一响应包裹：code=0 成功，非 0 见 [ErrorCode] */
data class ApiResponse<T>(val code: Int, val message: String, val data: T?) {
    companion object {
        fun <T> ok(data: T? = null): ApiResponse<T> = ApiResponse(0, "ok", data)
    }
}
