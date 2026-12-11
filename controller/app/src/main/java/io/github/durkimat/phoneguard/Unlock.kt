package io.github.durkimat.phoneguard

import android.content.Context
import io.github.durkimat.phoneguard.core.Boost
import io.github.durkimat.phoneguard.core.UnlockCode
import org.json.JSONArray

/**
 * The unlock code (docs/unlock-code.md): `*#` and six digits typed in the dialler move the phone to the mode the code was made for, for the
 * length it was made for, with no data. A code works once; five wrong ones in a row lock entry for a while (longer each time).
 */
object Unlock {
    sealed class Result {
        object NotACode : Result()
        object Off : Result()
        class Locked(val minutes: Int) : Result()
        object Wrong : Result()
        class Done(val mode: String, val minutes: Int) : Result()
    }

    private fun sp(c: Context) = c.createDeviceProtectedStorageContext().getSharedPreferences("unlock", Context.MODE_PRIVATE)

    /** Whether the phone can take codes (state.unlock.can): the app knows how. */
    fun state(c: Context): org.json.JSONObject {
        val uses = try { JSONArray(sp(c).getString("uses", "[]")) } catch (_: Exception) { JSONArray() }
        return org.json.JSONObject().put("can", true).put("used", uses).put("fails", sp(c).getInt("total_fails", 0))
    }

    @Synchronized fun enter(c: Context, dialed: String, now: Long = System.currentTimeMillis()): Result {
        val digits = UnlockCode.digitsIn(dialed) ?: return Result.NotACode
        val cfg = Store.config(c); val key = cfg?.unlockKey.orEmpty()
        if (key.isEmpty() || cfg == null || cfg.unlockModes.isEmpty()) return Result.Off
        val p = sp(c)
        val until = p.getLong("locked_until", 0)
        if (now < until) return Result.Locked(((until - now + 59_999) / 60_000).toInt())
        if (until > now + 24 * 3_600_000L) p.edit().remove("locked_until").apply()   // a clock that went backwards must not lock the phone for good
        val hit = UnlockCode.match(key, cfg.unlockModes, now, digits)
        val tag = "$digits"
        val used = p.getString("used", "").orEmpty().split(",").filter { it.isNotEmpty() }
        if (hit == null || "${hit.window}:$tag" in used) {
            val fails = p.getInt("fails", 0) + 1; val lock = UnlockCode.lockMinutes(fails)
            p.edit().putInt("fails", fails).putInt("total_fails", p.getInt("total_fails", 0) + 1).apply { if (lock > 0) putLong("locked_until", now + lock * 60_000L) }.apply()
            Log.log(c, "unlock: wrong code ($fails)")
            return if (lock > 0) Result.Locked(lock) else Result.Wrong
        }
        val uses = try { JSONArray(p.getString("uses", "[]")) } catch (_: Exception) { JSONArray() }
        uses.put(JSONArray().put(now).put(hit.mode).put(hit.minutes))
        val keep = JSONArray().also { k -> for (i in maxOf(0, uses.length() - 10) until uses.length()) k.put(uses.get(i)) }
        p.edit().putInt("fails", 0).remove("locked_until").putString("used", (listOf("${hit.window}:$tag") + used).take(30).joinToString(",")).putString("uses", keep.toString()).apply()
        // a boost: the more open of the mode and this one wins, and it ends by itself
        Store.setBoost(c, Boost(hit.mode, now + hit.minutes * 60_000L))
        Controller.evaluateAsync(c, "unlock code")
        Log.log(c, "unlock: ${hit.mode} for ${hit.minutes} min")
        return Result.Done(hit.mode, hit.minutes)
    }
}
