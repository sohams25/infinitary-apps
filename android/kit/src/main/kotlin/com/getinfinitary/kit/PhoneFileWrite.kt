package com.getinfinitary.kit

import java.io.File
import java.io.IOException

/** Writes [text] as [file] whole: a rename replaces the file, so a phone that stops mid-write keeps the one before. */
internal fun writeWhole(file: File, text: String) {
    val next = File(file.parentFile, file.name + ".new")
    next.writeText(text)
    if (!next.renameTo(file)) throw IOException("${file.name} could not be saved")
}
