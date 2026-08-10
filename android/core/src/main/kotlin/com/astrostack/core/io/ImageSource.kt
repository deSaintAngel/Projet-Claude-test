package com.astrostack.core.io

import java.io.File
import java.io.InputStream

/**
 * Abstraction d'un fichier d'entree.
 *
 * Le moteur ne connait ni `java.io.File` d'Android ni le Storage Access
 * Framework : l'application fournit une implementation adossee a un `Uri`
 * SAF, les tests unitaires en fournissent une adossee au disque. C'est ce
 * qui permet de compiler et de tester tout le coeur hors Android.
 */
interface ImageSource {
    /** Nom affichable, extension comprise. */
    val name: String

    /** Taille en octets, ou -1 si inconnue. */
    val size: Long get() = -1L

    fun open(): InputStream

    val extension: String
        get() = name.substringAfterLast('.', "").lowercase()
}

class FileImageSource(private val file: File) : ImageSource {
    override val name: String get() = file.name
    override val size: Long get() = file.length()
    override fun open(): InputStream = file.inputStream().buffered(1 shl 16)
    val path: String get() = file.absolutePath
}

class ByteArrayImageSource(override val name: String, private val bytes: ByteArray) : ImageSource {
    override val size: Long get() = bytes.size.toLong()
    override fun open(): InputStream = java.io.ByteArrayInputStream(bytes)
}
