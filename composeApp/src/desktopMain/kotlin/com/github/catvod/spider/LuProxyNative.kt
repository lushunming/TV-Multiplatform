package com.github.catvod.spider

/**
 * JNI 桥接，对应 native 库导出的 Java_com_github_catvod_spider_LuProxyNative_StartServer。
 * 包名必须保留 com.github.catvod.spider，否则 JNI 找不到符号。
 * 库由 com.corner.init.LuProxy 按平台路径 System.load。
 */
class LuProxyNative {
    /** 对应 Go 的 StartServer()，阻塞：在 12345 端口启动本地代理服务，直到服务退出才返回。 */
    external fun StartServer()
}
