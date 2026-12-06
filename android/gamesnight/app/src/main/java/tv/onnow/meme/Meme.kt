package tv.onnow.meme

import tv.onnow.adult.*
import tv.onnow.kit.*
import java.io.InputStream

/** What Do You Meme?: a picture goes up on the TV and everyone plays the caption that fits it best. */
class Hub(port: Int, asset: (String) -> InputStream?) : JudgeHub(port, "meme", asset, "", "meme", 8, 17) {
    override fun file(uri: String) = if (Regex("/m[0-9]{1,2}\\.jpg").matches(uri)) "meme$uri" else null
}

class MainActivity : GameActivity() {
    override val ports = intArrayOf(8392, 8393, 8394)
    override fun hub(port: Int, asset: (String) -> InputStream?) = Hub(port, asset)
    override fun scene(h: GameHub) = JudgeTable(this, h as Hub)
    override fun hud(h: GameHub) = JudgeHud(this, h as Hub, "WHAT DO YOU MEME?", "meme")
}
