package dev.camferry.provider

import android.os.Bundle
import camferry.FailureKind
import org.json.JSONObject

fun JSONObject.reply() = Bundle().apply { putString("result", this@reply.toString()) }

fun Exception.failureReply(message: String, kind: FailureKind = FailureKind.classify(this)) =
    Bundle().apply {
        putString("error", message)
        putString("errorCode", kind.name)
    }
