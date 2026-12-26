package android.util
import java.io.*
class AtomicFile(val baseFile: File) {
    fun openRead() = FileInputStream(baseFile)
    fun startWrite() = FileOutputStream(File(baseFile.path + ".new"))
    fun finishWrite(out: FileOutputStream) { out.close(); check(File(baseFile.path+".new").renameTo(baseFile)) }
    fun failWrite(out: FileOutputStream) { out.close(); File(baseFile.path+".new").delete() }
    fun delete() { baseFile.delete(); File(baseFile.path+".new").delete() }
}
