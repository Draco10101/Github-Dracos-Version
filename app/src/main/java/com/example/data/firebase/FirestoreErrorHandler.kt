package com.example.data.firebase

import android.util.Log
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FirebaseFirestoreException
import kotlinx.coroutines.CancellationException
import org.json.JSONArray
import org.json.JSONObject

enum class OperationType(val value: String) {
    CREATE("create"),
    UPDATE("update"),
    DELETE("delete"),
    LIST("list"),
    GET("get"),
    WRITE("write")
}

fun handleFirestoreError(
    exception: Throwable,
    operationType: OperationType,
    path: String?
): String {
    val causes = generateSequence(exception) { it.cause }
    val rootError = causes.firstOrNull { it is FirebaseFirestoreException }
        ?: causes.firstOrNull { it !is CancellationException }
        ?: exception

    val currentUser = FirebaseAuth.getInstance().currentUser

    val providerInfoList = currentUser?.providerData?.map { provider ->
        JSONObject().apply {
            put("providerId", provider.providerId)
            put("email", provider.email)
        }
    } ?: emptyList()

    val authInfoJson = JSONObject().apply {
        put("userId", currentUser?.uid)
        put("email", currentUser?.email)
        put("emailVerified", currentUser?.isEmailVerified)
        put("tenantId", currentUser?.tenantId)
        put("providerInfo", JSONArray(providerInfoList))
    }

    val errorInfoJson = JSONObject().apply {
        put("error", rootError.message ?: rootError.toString())
        put("operationType", operationType.value)
        put("path", path)
        put("authInfo", authInfoJson)
    }

    val jsonString = errorInfoJson.toString()
    Log.e("FirestoreError", "Firestore Error: $jsonString")
    val severity = when {
        rootError is FirebaseFirestoreException &&
            rootError.code == FirebaseFirestoreException.Code.PERMISSION_DENIED ->
            com.example.data.diagnostics.ErrorSeverity.HIGH
        rootError is FirebaseFirestoreException &&
            rootError.code == FirebaseFirestoreException.Code.UNAUTHENTICATED ->
            com.example.data.diagnostics.ErrorSeverity.HIGH
        else -> com.example.data.diagnostics.ErrorSeverity.MEDIUM
    }
    com.example.data.diagnostics.AppErrorRecorder.record(
        severity = severity,
        source = com.example.data.diagnostics.ErrorSource.FIRESTORE,
        title = "Firestore ${operationType.value.uppercase()} failed",
        detail = rootError.message ?: rootError.toString(),
        targetPath = path.orEmpty(),
        category = "Firestore/Sync"
    )
    return jsonString
}
