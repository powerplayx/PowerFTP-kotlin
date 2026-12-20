package com.powerftp.kotlin.core

import java.io.File
import java.nio.file.Files
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class ServeValidationTest {
    private fun newDir(): File = Files.createTempDirectory("powerftp-serve").toFile()

    @Test
    fun acceptsValidServeSettings() {
        val root = newDir()
        try {
            assertNull(ServeValidation.validate(root.absolutePath, "receiver", "secret", 2121))
            assertNull(ServeValidation.validate(" ${root.absolutePath} ", " receiver ", "secret", 2121))
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun rejectsInvalidReceiveFolders() {
        val root = newDir()
        val file = File(root, "not-a-folder.txt").apply { writeText("x") }
        try {
            assertNotNull(ServeValidation.validate("", "receiver", "secret", 2121))
            assertNotNull(ServeValidation.validate("relative/folder", "receiver", "secret", 2121))
            assertNotNull(ServeValidation.validate(File(root, "missing").absolutePath, "receiver", "secret", 2121))
            assertNotNull(ServeValidation.validate(file.absolutePath, "receiver", "secret", 2121))
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun rejectsInvalidCredentialsAndPorts() {
        val root = newDir()
        try {
            val path = root.absolutePath
            assertNotNull(ServeValidation.validate(path, "", "secret", 2121))
            assertNotNull(ServeValidation.validate(path, "   ", "secret", 2121))
            assertNotNull(ServeValidation.validate(path, "bad\nuser", "secret", 2121))
            assertNotNull(ServeValidation.validate(path, "receiver", "", 2121))
            assertNotNull(ServeValidation.validate(path, "receiver", "bad\npass", 2121))
            assertNotNull(ServeValidation.validate(path, "receiver", "secret", 0))
            assertNotNull(ServeValidation.validate(path, "receiver", "secret", 65536))
            assertNotNull(ServeValidation.validate(path, "receiver", "secret", 21))
            assertNull(ServeValidation.validate(path, "receiver", "secret", 1024))
            assertNull(ServeValidation.validate(path, "receiver", "secret", 21, minPort = 1))
        } finally {
            root.deleteRecursively()
        }
    }
}
