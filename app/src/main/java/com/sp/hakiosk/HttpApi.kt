package com.sp.hakiosk

import android.util.Log
import fi.iki.elonen.NanoHTTPD
import org.json.JSONObject
import java.io.IOException

/**
 * Local HTTP API (default port 2323). Disabled when the API password is empty.
 * Auth: `?password=...` or header `X-Password`.
 */
class HttpApi(private val config: Config) {
    private var server: NanoHTTPD? = null

    fun start() {
        stop()
        if (config.apiPassword.isBlank()) return
        val s = object : NanoHTTPD(config.apiPort) {
            override fun serve(session: IHTTPSession): Response = handle(session)
        }
        try {
            s.start(NanoHTTPD.SOCKET_READ_TIMEOUT, true)
            server = s
            Log.i(Kiosk.TAG, "HTTP API on port ${config.apiPort}")
        } catch (e: IOException) {
            Log.w(Kiosk.TAG, "HTTP API start failed", e)
        }
    }

    fun stop() {
        server?.stop()
        server = null
    }

    private fun handle(s: NanoHTTPD.IHTTPSession): NanoHTTPD.Response {
        fun q(name: String): String? = s.parameters[name]?.firstOrNull()
        val pw = s.headers["x-password"] ?: q("password")
        if (pw != config.apiPassword) return json(NanoHTTPD.Response.Status.UNAUTHORIZED, err("unauthorized"))

        fun run(cmd: String, value: String?): NanoHTTPD.Response {
            if (value == null) return json(NanoHTTPD.Response.Status.BAD_REQUEST, err("missing parameter"))
            val e = CommandHandler.handle(cmd, value)
            return if (e == null) json(NanoHTTPD.Response.Status.OK, JSONObject().put("ok", true))
            else json(NanoHTTPD.Response.Status.BAD_REQUEST, err(e))
        }

        return when (s.uri.trimEnd('/')) {
            "/api/state" -> json(NanoHTTPD.Response.Status.OK, Kiosk.stateJson())
            "/api/screen" -> run("screen", q("on")?.let { if (it == "1" || it == "true" || it == "on") "ON" else "OFF" })
            "/api/brightness" -> run("brightness", q("v"))
            "/api/reload" -> run("reload", "")
            "/api/url" -> run("url", q("u"))
            "/api/mode" -> run("screen_mode", q("m"))
            "/api/timeout" -> run("screen_timeout", q("v"))
            "/api/sensitivity" -> run("motion_sensitivity", q("v"))
            "/api/restart" -> run("restart_app", "")
            else -> json(NanoHTTPD.Response.Status.NOT_FOUND, err("not found"))
        }
    }

    private fun err(msg: String) = JSONObject().put("ok", false).put("error", msg)

    private fun json(status: NanoHTTPD.Response.Status, body: JSONObject) =
        NanoHTTPD.newFixedLengthResponse(status, "application/json", body.toString())
}
