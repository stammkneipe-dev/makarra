package dev.stammkneipe.makarra.maestro

import okhttp3.Interceptor
import okhttp3.Response
import java.io.IOException

/** The fixture's fake key; accepted by TokenShape and never leaves the process. */
val MAESTRO_TOKEN = "stk_v1_" + "4Fq9".repeat(11) + "_" + "Zk2m".repeat(11)

/** Belt and braces beside the removed INTERNET permission: no OkHttp call can open a socket. */
object DenyNetworkInterceptor : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response = throw IOException("maestro: network is disabled")
}
