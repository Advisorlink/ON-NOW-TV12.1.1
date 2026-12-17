package tv.vesper.app

import android.net.Uri
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.HttpDataSource
import androidx.media3.datasource.TransferListener

/**
 * The provider's file link is only good while its one connection is alive. When the server has dropped that connection
 * and thrown the link away (it answers 4xx), ask for a fresh link there and then and carry on from the same byte,
 * instead of retrying the dead link until the picture freezes.
 */
@UnstableApi
class FreshLinkDataSource(private val inner: DataSource, private val resolver: VodRelayResolver, private val onRefreshed: () -> Unit) : DataSource {
    override fun addTransferListener(transferListener: TransferListener) = inner.addTransferListener(transferListener)
    override fun open(dataSpec: DataSpec): Long = try { inner.open(dataSpec) } catch (e: HttpDataSource.InvalidResponseCodeException) {
        if (e.responseCode !in 400..499) throw e
        runCatching { inner.close() }; resolver.invalidate(); onRefreshed()
        inner.open(dataSpec)
    }
    override fun read(buffer: ByteArray, offset: Int, length: Int): Int = inner.read(buffer, offset, length)
    override fun getUri(): Uri? = inner.uri
    override fun getResponseHeaders(): Map<String, List<String>> = inner.responseHeaders
    override fun close() = inner.close()

    class Factory(private val inner: DataSource.Factory, private val resolver: VodRelayResolver, private val onRefreshed: () -> Unit) : DataSource.Factory {
        override fun createDataSource(): DataSource = FreshLinkDataSource(inner.createDataSource(), resolver, onRefreshed)
    }
}
