package app.morphe.patches.pixelcamera.parity

import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.rawResourcePatch
import com.reandroid.json.JSONArray
import com.reandroid.json.JSONObject
import java.io.File
import java.io.InputStream
import java.io.RandomAccessFile
import java.security.MessageDigest
import java.util.zip.ZipInputStream

private const val stockPackage = "com.google.android.GoogleCamera"
private const val looksLibrary = "lib/arm64-v8a/libpropatcher.so"
private const val startupLibrary = "lib/arm64-v8a/libgcastartup.so"
private const val optionalAionResource = "fairphone-optional-aion"

private fun resource(path: String): InputStream =
    object {}.javaClass.classLoader.getResourceAsStream("camera-11.3/$path")
        ?: throw PatchException("Missing Camera 11.3 patch resource $path")

private fun hasOptionalAion(): Boolean =
    object {}.javaClass.classLoader.getResourceAsStream("camera-11.3/$optionalAionResource")?.use { true } ?: false

private fun digest(file: File): String {
    val sha = MessageDigest.getInstance("SHA-256")
    file.inputStream().use { input ->
        val buffer = ByteArray(65536)
        while (true) {
            val count = input.read(buffer)
            if (count < 0) break
            sha.update(buffer, 0, count)
        }
    }
    return sha.digest().joinToString("") { "%02x".format(it.toInt() and 255) }
}

private fun patchFairphoneStartupLibrary(library: File) {
    // 11.3 arm64, build ID 161e6b0761662560805cd94e575570a4.
    val expectedHash = "58629f5dbb2af0073f5257f75723c9d8e06c4907d4abb22ea03dad26e2b055f3"
    if (library.length() != 201399872L || digest(library) != expectedHash) {
        throw PatchException("Unexpected $startupLibrary. Select the complete stock Camera 11.3 APKM.")
    }
    // Keep the instruction edit type local to the patch function so the bundle
    // includes it with the generated Camera113PatchKt companion classes.
    data class Arm64InstructionEdit(val offset: Long, val original: Int, val replacement: Int)

    // Instruction words are in file byte order for RandomAccessFile.
    val edits = listOf(
        // Gcam_Create still attempts AION initialization in the constructor's optional mode.
        Arm64InstructionEdit(0x32a4f0c, 0x21008052, 0x01008052),

        // RunMergeCpu reaches Sabre spatial_merge.cc, which still selects GxpImageAllocator
        // for its merged output. On FP4 that allocator returns null after failing to open
        // its DMA-BUF heap. These three calls select the buffer allocator for the planar
        // and interleaved outputs. Use Google's built-in ImageSampleAllocator (0x72cac94),
        // which implements the same allocation and release interface with aligned CPU memory.
        Arm64InstructionEdit(0x4f0c298, 0x0c241694, 0x7ffa8e94.toInt()),
        Arm64InstructionEdit(0x4f0c53c, 0x63231694, 0xd6f98e94.toInt()),
        Arm64InstructionEdit(0x4f0c78c, 0xcf221694.toInt(), 0x42f98e94),

        // MergeShot has already merged the RAW frames when it builds its logged MakerNote thumbnail.
        // x8 holds the source view's CPU address at 0x32dafb4. If it is null, take the
        // existing no-thumbnail path to 0x32db110, before any thumbnail allocation.
        // Reorder the original loads and reuse the output address already held in callee-saved
        // x22. The valid-buffer path reaches the original call with the same arguments.
        Arm64InstructionEdit(0x32dafb4, 0x600741ad, 0xe80a00b4.toInt()), // cbz x8, 0x32db110
        Arm64InstructionEdit(0x32dafc4, 0x482b40f9, 0x600741ad), // ldp q0, q1, [x27, #0x20]
        Arm64InstructionEdit(0x32dafd4, 0x012142b9, 0x482b40f9), // ldr x8, [x26, #0x50]
        Arm64InstructionEdit(0x32dafd8, 0xe8174091.toInt(), 0x012142b9), // ldr w1, [x8, #0x220]
        Arm64InstructionEdit(0x32dafe0, 0x08011191, 0xe80316aa.toInt()), // mov x8, x22
    )
    RandomAccessFile(library, "rw").use { binary ->
        for (edit in edits) {
            binary.seek(edit.offset)
            if (binary.readInt() != edit.original) {
                throw PatchException("Unexpected instruction at 0x${edit.offset.toString(16)} in $startupLibrary.")
            }
        }
        for (edit in edits) {
            binary.seek(edit.offset)
            binary.writeInt(edit.replacement)
        }
    }
}

private fun unpackResourcesZip(apkRoot: File) {
    apkRoot.resolve("res").deleteRecursively()
    val canonicalRoot = apkRoot.canonicalPath + File.separator
    resource("resources.zip").use { stream ->
        ZipInputStream(stream).use { zip ->
            while (true) {
                val entry = zip.nextEntry ?: break
                if (entry.isDirectory) continue
                val target = apkRoot.resolve(entry.name)
                if (!target.canonicalPath.startsWith(canonicalRoot)) {
                    throw PatchException("Unsafe resource path ${entry.name}")
                }
                target.parentFile?.mkdirs()
                target.outputStream().use { output -> zip.copyTo(output) }
            }
        }
    }
}

private fun updateUncompressedFiles(workspace: File) {
    val target = workspace.resolve("uncompressed-files.json")
    val json = if (target.isFile) JSONObject(target.readText()) else JSONObject()
    val kept = LinkedHashSet<String>()
    json.optJSONArray("paths")?.let { existing ->
        for (index in 0 until existing.length()) {
            val path = existing.getString(index)
            if (!path.startsWith("res/")) {
                kept.add(path)
            }
        }
    }
    resource("uncompressed-resources.txt").bufferedReader().useLines { lines ->
        lines.filter { it.isNotEmpty() }.forEach { kept.add(it) }
    }
    val pathsArray = JSONArray()
    kept.forEach { pathsArray.put(it) }
    json.put("paths", pathsArray)
    target.writeText(json.toString())
}

@Suppress("unused")
val pixelCamera113Patch = rawResourcePatch(
    name = "Pixel Camera 11.3 Custom Looks Beta",
    description = "Includes the Camera 11.3 feature set, custom .cube Looks, Look restoration, and photo sharpness and noise reduction fixes. Requires the complete APKM and Android 17.",
    default = true,
) {
    compatibleWith(stockPackage to setOf("11.3.038.1025013078.20"))
    execute {
        val entries = listApkEntries().toSet()
        // Keep the input's stock, device-specific models. The patch only
        // requires the camera library and the Portrait models it selects.
        val required = listOf(
            startupLibrary,
            "assets/1c33c30c31a74d99b66f54c22014a27a/1c33c30c31a74d99b66f54c22014a27a.uncompressed",
            "assets/midasnet_mobilenetv2_dptmqn_dec256_sep_082421_384_384_fp16_opt.tflite.uncompressed",
            "assets/portrait_matting_mask_1024_768.tflite.uncompressed",
            "assets/matting_v2_768.f16.tflite.uncompressed",
        )
        val missing = required.firstOrNull { it !in entries }
        if (missing != null) throw PatchException("Missing $missing. Select the complete Pixel Camera 11.3 APKM.")
        val files = resource("stock-dex-sha256.txt").bufferedReader().use { it.readLines() }.map { line ->
            val (name, sha) = line.split('\t')
            val file = get(name)
            if (digest(file) != sha) throw PatchException("Unexpected $name. Select the supported Pixel Camera 11.3 APKM.")
            name to file
        }
        if (hasOptionalAion()) patchFairphoneStartupLibrary(get(startupLibrary))
        val workspace = get("AndroidManifest.xml").parentFile
        val apkRoot = get("pinlist.meta").parentFile
        unpackResourcesZip(apkRoot)
        updateUncompressedFiles(workspace)
        val library = apkRoot.resolve(looksLibrary)
        library.parentFile.mkdirs()
        resource(looksLibrary).use { input -> library.outputStream().use { input.copyTo(it) } }
        files.forEach { (name, file) ->
            resource(name).use { input -> file.outputStream().use { input.copyTo(it) } }
        }
    }
}
