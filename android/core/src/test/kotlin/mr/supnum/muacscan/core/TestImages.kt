package mr.supnum.muacscan.core

import java.io.File
import javax.imageio.ImageIO

/** Loads test resources (PNG via javax.imageio, available on the JVM test classpath). */
object TestImages {
    fun resource(path: String): File = File(javaClass.getResource(path)!!.toURI())

    /** Grayscale PNG → values 0..255, row-major. */
    fun gray(path: String): Triple<Int, Int, IntArray> {
        val img = ImageIO.read(resource(path))
        val r = img.raster
        val out = IntArray(img.width * img.height) { i -> r.getSample(i % img.width, i / img.width, 0) }
        return Triple(img.width, img.height, out)
    }

    /** RGB(A) PNG → ARGB ints. */
    fun argb(path: String): Triple<Int, Int, IntArray> {
        val img = ImageIO.read(resource(path))
        return Triple(img.width, img.height, img.getRGB(0, 0, img.width, img.height, null, 0, img.width))
    }
}
