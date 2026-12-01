package com.lensen.one.server.common

class ApiException(val errorCode: ErrorCode, detail: String? = null) :
    RuntimeException(detail ?: errorCode.message)
