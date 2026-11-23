package tv.rebornplay

import android.app.Application

/** ON NOW TV V2 keeps the original ON NOW TV wording in the shared player / Live TV screens: nothing to rewrite. */
object Rebrand {
    fun fix(s: CharSequence): String? = null
    fun install(app: Application) { Gorilla.init(app) }
}
