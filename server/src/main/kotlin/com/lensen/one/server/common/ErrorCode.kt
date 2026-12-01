package com.lensen.one.server.common

import org.springframework.http.HttpStatus

enum class ErrorCode(val code: Int, val status: HttpStatus, val message: String) {
    OK(0, HttpStatus.OK, "ok"),

    BAD_REQUEST(40000, HttpStatus.BAD_REQUEST, "请求参数错误"),
    INVALID_JOIN_CODE(40001, HttpStatus.BAD_REQUEST, "加入码无效"),
    NOT_TENANT_ADMIN(40300, HttpStatus.FORBIDDEN, "无权限"),

    UNAUTHORIZED(40100, HttpStatus.UNAUTHORIZED, "未登录或凭证已失效"),
    USERNAME_OR_PASSWORD_WRONG(40101, HttpStatus.BAD_REQUEST, "用户名或密码错误"),

    FORBIDDEN(40301, HttpStatus.FORBIDDEN, "无权限执行该操作"),

    NOT_FOUND(40400, HttpStatus.NOT_FOUND, "资源不存在"),

    USERNAME_EXISTS(40901, HttpStatus.CONFLICT, "用户名已存在"),
    PRESET_IN_USE(40902, HttpStatus.CONFLICT, "该预设已被账目引用，无法删除"),
    ALREADY_EXISTS(40903, HttpStatus.CONFLICT, "名称已存在"),

    ACCOUNT_LOCKED(42901, HttpStatus.TOO_MANY_REQUESTS, "登录失败次数过多，账号已临时锁定"),
    TOO_MANY_ATTEMPTS(42902, HttpStatus.TOO_MANY_REQUESTS, "操作过于频繁，请稍后再试"),

    SYSTEM_ERROR(50000, HttpStatus.INTERNAL_SERVER_ERROR, "系统繁忙，请稍后重试"),
}
