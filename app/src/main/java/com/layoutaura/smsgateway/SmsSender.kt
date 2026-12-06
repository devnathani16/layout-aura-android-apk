package com.layoutaura.smsgateway

import android.annotation.SuppressLint
import android.content.Context
import android.os.Build
import android.telephony.SmsManager
import android.telephony.SubscriptionInfo
import android.telephony.SubscriptionManager
import org.json.JSONArray
import org.json.JSONObject

object SmsSender {

    @SuppressLint("MissingPermission")
    fun getActiveSims(context: Context): JSONArray {
        val arr = JSONArray()
        try {
            val subMgr = context.getSystemService(SubscriptionManager::class.java) ?: return arr
            val list: List<SubscriptionInfo> = subMgr.activeSubscriptionInfoList ?: emptyList()
            for (info in list.sortedBy { it.simSlotIndex }) {
                val obj = JSONObject()
                obj.put("slot", info.simSlotIndex + 1)
                obj.put("sub_id", info.subscriptionId)
                obj.put("carrier", info.carrierName?.toString() ?: "SIM ${info.simSlotIndex + 1}")
                val num = try {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                        subMgr.getPhoneNumber(info.subscriptionId)
                    } else {
                        @Suppress("DEPRECATION")
                        info.number ?: ""
                    }
                } catch (_: Exception) {
                    ""
                }
                obj.put("number", num)
                arr.put(obj)
            }
        } catch (_: Exception) {
            // Permission or single-SIM fallback
        }
        return arr
    }

    @SuppressLint("MissingPermission")
    fun send(context: Context, phoneNumber: String, message: String, simSlot: Int? = null) {
        val smsManager = resolveSmsManager(context, simSlot)
        val parts = smsManager.divideMessage(message)
        if (parts.size > 1) {
            smsManager.sendMultipartTextMessage(phoneNumber, null, parts, null, null)
        } else {
            smsManager.sendTextMessage(phoneNumber, null, message, null, null)
        }
    }

    @SuppressLint("MissingPermission")
    private fun resolveSmsManager(context: Context, simSlot: Int?): SmsManager {
        if (simSlot != null && simSlot > 0) {
            try {
                val subMgr = context.getSystemService(SubscriptionManager::class.java)
                val match = subMgr?.activeSubscriptionInfoList?.firstOrNull { it.simSlotIndex == simSlot - 1 }
                if (match != null) {
                    return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                        context.getSystemService(SmsManager::class.java).createForSubscriptionId(match.subscriptionId)
                    } else {
                        @Suppress("DEPRECATION")
                        SmsManager.getSmsManagerForSubscriptionId(match.subscriptionId)
                    }
                }
            } catch (_: Exception) {
                // Fall back to default SmsManager
            }
        }

        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            context.getSystemService(SmsManager::class.java)
        } else {
            @Suppress("DEPRECATION")
            SmsManager.getDefault()
        }
    }
}
