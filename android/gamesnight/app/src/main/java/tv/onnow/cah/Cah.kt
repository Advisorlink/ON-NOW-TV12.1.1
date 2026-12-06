package tv.onnow.cah

import tv.onnow.adult.*
import tv.onnow.kit.*
import java.io.InputStream

/** Cards Against Humanity: fill the blank on the black card with the funniest white card in your hand. */
class Hub(port: Int, asset: (String) -> InputStream?) : JudgeHub(port, "cah", asset, "cah_black", "cah_white", 10)

class MainActivity : GameActivity() {
    override val ports = intArrayOf(8372, 8373, 8374)
    override fun hub(port: Int, asset: (String) -> InputStream?) = Hub(port, asset)
    override fun scene(h: GameHub) = JudgeTable(this, h as Hub)
    override fun hud(h: GameHub) = JudgeHud(this, h as Hub, "CARDS AGAINST HUMANITY", "cah")
}
