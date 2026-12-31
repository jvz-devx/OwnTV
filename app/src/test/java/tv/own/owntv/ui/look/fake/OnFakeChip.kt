package tv.own.owntv.ui.look.fake

import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.InputStream
import org.junit.runners.BlockJUnit4ClassRunner

/**
 * Runs a test with the graphics chip, the clock and the message queues of this package in the place of those of Android.
 * Only that test: it gets the classes of the app from a loader of its own, which changes the names in them. All other tests
 * keep the empty Android they know.
 */
class OnFakeChip(test: Class<*>) : BlockJUnit4ClassRunner(Renamed(test.classLoader!!).loadClass(test.name))

private class Renamed(private val app: ClassLoader) : ClassLoader(app) {
    override fun loadClass(name: String, resolve: Boolean): Class<*> = synchronized(this) {
        if (!name.startsWith(APP)) return super.loadClass(name, resolve)
        findLoadedClass(name) ?: run {
            val file = app.getResourceAsStream(name.replace('.', '/') + ".class") ?: throw ClassNotFoundException(name)
            val bytes = file.use(::renamed)
            defineClass(name, bytes, 0, bytes.size)
        }
    }

    /** Every name in a class file is in the list at its start, and the rest only says which one of those. */
    private fun renamed(file: InputStream): ByteArray {
        val from = DataInputStream(file.buffered())
        val bytes = ByteArrayOutputStream()
        val to = DataOutputStream(bytes)
        fun copy(count: Int) = to.write(ByteArray(count).also(from::readFully))
        copy(8)
        val count = from.readUnsignedShort()
        to.writeShort(count)
        var at = 1
        while (at < count) {
            val kind = from.readUnsignedByte()
            to.writeByte(kind)
            when (kind) {
                TEXT -> to.writeUTF(FAKES.fold(from.readUTF()) { text, (real, fake) -> text.replace(real, fake) })
                7, 8, 16, 19, 20 -> copy(2)
                15 -> copy(3)
                LONG, DOUBLE -> copy(8)
                else -> copy(4)
            }
            // These two count for two.
            at += if (kind == LONG || kind == DOUBLE) 2 else 1
        }
        from.copyTo(to)
        return bytes.toByteArray()
    }

    private companion object {
        const val APP = "tv.own.owntv."
        const val TEXT = 1
        const val LONG = 5
        const val DOUBLE = 6

        /** With all that begins with it: HandlerThread as well, and a FrameCallback. */
        val FAKES = listOf(
            "android/opengl/GLES30", "android/opengl/EGL", "android/util/Log", "android/os/Handler", "android/os/Looper", "android/os/SystemClock",
            "android/view/Choreographer", "android/content/Context", "android/content/res/Resources", "android/content/res/AssetManager",
        ).map { it to "tv/own/owntv/ui/look/fake/" + it.substringAfterLast('/') }
    }
}
