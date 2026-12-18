package com.monetka.app

import java.net.HttpURLConnection
import java.net.URL

object SupabaseConnection {
    fun check() {
        val endpoint = URL(BuildConfig.SUPABASE_URL.trimEnd('/') + "/auth/v1/health")
        val connection = (endpoint.openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 10000
            readTimeout = 10000
            setRequestProperty("apikey", BuildConfig.SUPABASE_PUBLISHABLE_KEY)
        }
        try {
            val status = connection.responseCode
            if (status !in 200..299) {
                throw IllegalStateException("HTTP $status")
            }
        } finally {
            connection.disconnect()
        }
    }
}
