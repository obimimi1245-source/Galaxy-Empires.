
package com.galaxyempires

import android.content.res.AssetManager
import fi.iki.elonen.NanoHTTPD
import org.json.JSONObject
import java.net.Inet4Address
import java.net.NetworkInterface
import java.util.concurrent.ConcurrentHashMap

object LocalServer {
    private var server: NanoHTTPD? = null
    private val rooms = ConcurrentHashMap<String, Room>()

    private data class Room(
        var metal: Int = 100,
        var energy: Int = 100,
        var mines: Int = 0,
        val players: MutableSet<String> = ConcurrentHashMap.newKeySet()
    )

    @Synchronized
    fun start(assets: AssetManager) {
        if (server != null) return

        server = object : NanoHTTPD("0.0.0.0", 8080) {
            override fun serve(session: IHTTPSession): NanoHTTPD.Response {
                if (session.uri == "/" || session.uri == "/index.html") {
                    val html = assets.open("index.html").bufferedReader().use { it.readText() }
                    return newFixedLengthResponse(
                        NanoHTTPD.Response.Status.OK,
                        "text/html; charset=utf-8",
                        html
                    )
                }

                if (session.uri == "/api/info") {
                    return json(JSONObject().put("ip", lanIp()))
                }

                val body = HashMap<String, String>()
                if (session.method == Method.POST) {
                    try {
                        session.parseBody(body)
                    } catch (_: Exception) {}
                }

                val data = try {
                    JSONObject(body["postData"] ?: "{}")
                } catch (_: Exception) {
                    JSONObject()
                }

                if (session.uri == "/api/create" && session.method == Method.POST) {
                    var code = (1000..9999).random().toString()
                    while (rooms.containsKey(code)) {
                        code = (1000..9999).random().toString()
                    }
                    rooms[code] = Room()
                    return json(JSONObject().put("code", code))
                }

                if (session.uri == "/api/join" && session.method == Method.POST) {
                    val code = data.optString("code")
                    val room = rooms[code] ?: return json(
                        JSONObject().put("error", "Комната не найдена"),
                        NanoHTTPD.Response.Status.NOT_FOUND
                    )
                    room.players.add(session.remoteIpAddress)
                    return json(state(code, room))
                }

                if (session.uri == "/api/state") {
                    val code = session.parameters["code"]?.firstOrNull() ?: ""
                    val room = rooms[code] ?: return json(
                        JSONObject().put("error", "Комната не найдена"),
                        NanoHTTPD.Response.Status.NOT_FOUND
                    )
                    return json(state(code, room))
                }

                if (session.uri == "/api/mine" && session.method == Method.POST) {
                    val code = data.optString("code")
                    val room = rooms[code] ?: return json(
                        JSONObject().put("error", "Комната не найдена"),
                        NanoHTTPD.Response.Status.NOT_FOUND
                    )
                    if (room.metal >= 50) {
                        room.metal -= 50
                        room.mines++
                    }
                    return json(state(code, room))
                }

                return newFixedLengthResponse(
                    NanoHTTPD.Response.Status.NOT_FOUND,
                    "text/plain",
                    "Not found"
                )
            }
        }

        try {
            server!!.start(5000, false)
        } catch (_: Exception) {
            server = null
            return
        }

        Thread {
            while (true) {
                try {
                    Thread.sleep(5000)
                } catch (_: Exception) {}
                rooms.values.forEach {
                    it.energy += 2
                    it.metal += it.mines * 2
                }
            }
        }.apply {
            isDaemon = true
            start()
        }
    }

    private fun state(code: String, r: Room) =
        JSONObject()
            .put("code", code)
            .put("metal", r.metal)
            .put("energy", r.energy)
            .put("mines", r.mines)
            .put("players", r.players.size + 1)

    private fun json(
        obj: JSONObject,
        status: NanoHTTPD.Response.IStatus = NanoHTTPD.Response.Status.OK
    ): NanoHTTPD.Response {
        return NanoHTTPD.newFixedLengthResponse(
            status,
            "application/json; charset=utf-8",
            obj.toString()
        )
    }

    private fun lanIp(): String {
        try {
            val interfaces = NetworkInterface.getNetworkInterfaces()
            while (interfaces.hasMoreElements()) {
                val addresses = interfaces.nextElement().inetAddresses
                while (addresses.hasMoreElements()) {
                    val a = addresses.nextElement()
                    if (!a.isLoopbackAddress && a is Inet4Address) {
                        return a.hostAddress ?: "127.0.0.1"
                    }
                }
            }
        } catch (_: Exception) {}
        return "127.0.0.1"
    }
}
