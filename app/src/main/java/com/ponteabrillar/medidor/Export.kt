package com.ponteabrillar.medidor

import android.content.Context
import android.net.Uri
import androidx.core.content.FileProvider
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Guarda el escaneo en dos formatos (PLY y GLB) dentro de la app y devuelve
 * sus URIs para compartirlos. Lista vacía si no hay puntos.
 */
fun exportScan(context: Context, scan: ScanBuffer): ArrayList<Uri> {
    val (xyz, count) = scan.copyOf()
    val uris = ArrayList<Uri>()
    if (count == 0) return uris

    val dir = File(context.filesDir, "scans").apply { mkdirs() }
    val stamp = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date())
    val glb = File(dir, "escaneo-$stamp.glb")
    val ply = File(dir, "escaneo-$stamp.ply")
    writeGlb(glb, xyz, count)
    writePly(ply, xyz, count)

    val authority = "${context.packageName}.fileprovider"
    uris.add(FileProvider.getUriForFile(context, authority, glb))
    uris.add(FileProvider.getUriForFile(context, authority, ply))
    return uris
}

/** Nube de puntos PLY binaria (little endian), con coordenadas x, y, z en metros. */
fun writePly(file: File, xyz: FloatArray, count: Int) {
    val header = "ply\n" +
        "format binary_little_endian 1.0\n" +
        "element vertex $count\n" +
        "property float x\n" +
        "property float y\n" +
        "property float z\n" +
        "end_header\n"
    val headerBytes = header.toByteArray(Charsets.US_ASCII)
    val bb = ByteBuffer.allocate(headerBytes.size + count * 12).order(ByteOrder.LITTLE_ENDIAN)
    bb.put(headerBytes)
    for (i in 0 until count * 3) bb.putFloat(xyz[i])
    file.writeBytes(bb.array())
}

/** Modelo glTF 2.0 binario (.glb) con los puntos como primitiva POINTS. */
fun writeGlb(file: File, xyz: FloatArray, count: Int) {
    val binLen = count * 12
    val mn = floatArrayOf(Float.MAX_VALUE, Float.MAX_VALUE, Float.MAX_VALUE)
    val mx = floatArrayOf(-Float.MAX_VALUE, -Float.MAX_VALUE, -Float.MAX_VALUE)
    for (i in 0 until count) {
        for (k in 0..2) {
            val v = xyz[i * 3 + k]
            if (v < mn[k]) mn[k] = v
            if (v > mx[k]) mx[k] = v
        }
    }

    val json = """{"asset":{"version":"2.0","generator":"Medidor"},""" +
        """"scene":0,"scenes":[{"nodes":[0]}],"nodes":[{"mesh":0}],""" +
        """"meshes":[{"primitives":[{"attributes":{"POSITION":0},"mode":0}]}],""" +
        """"accessors":[{"bufferView":0,"componentType":5126,"count":$count,"type":"VEC3",""" +
        """"min":[${mn[0]},${mn[1]},${mn[2]}],"max":[${mx[0]},${mx[1]},${mx[2]}]}],""" +
        """"bufferViews":[{"buffer":0,"byteOffset":0,"byteLength":$binLen,"target":34962}],""" +
        """"buffers":[{"byteLength":$binLen}]}"""

    val jsonBytes = json.toByteArray(Charsets.UTF_8)
    val jsonPad = (4 - jsonBytes.size % 4) % 4          // el JSON se rellena con espacios
    val jsonLen = jsonBytes.size + jsonPad
    val total = 12 + 8 + jsonLen + 8 + binLen

    val bb = ByteBuffer.allocate(total).order(ByteOrder.LITTLE_ENDIAN)
    bb.putInt(0x46546C67)          // "glTF"
    bb.putInt(2)                   // versión 2
    bb.putInt(total)
    bb.putInt(jsonLen)
    bb.putInt(0x4E4F534A)          // "JSON"
    bb.put(jsonBytes)
    repeat(jsonPad) { bb.put(0x20) }
    bb.putInt(binLen)
    bb.putInt(0x004E4942)          // "BIN\0"
    for (i in 0 until count * 3) bb.putFloat(xyz[i])

    file.writeBytes(bb.array())
}
