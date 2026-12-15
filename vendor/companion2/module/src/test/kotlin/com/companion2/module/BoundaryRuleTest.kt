package com.companion2.module

import com.tngtech.archunit.core.domain.JavaClasses
import com.tngtech.archunit.core.importer.ClassFileImporter
import com.tngtech.archunit.lang.ArchRule
import com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * SKIPPED-with-reason list:
 * - Keystore/CE-storage: needs Android integration (B1)
 * - Backup and device-transfer exclusion: needs Android integration (B1)
 * - FLAG_SECURE: needs Android integration (B1)
 * - Receiver-side warmth-bias handling: needs IntimacyBridge (B1)
 */
class BoundaryRuleTest {

    private val classes: JavaClasses = ClassFileImporter().importPackages("com.companion2.module")

    @Test
    fun contractRule_moduleNeverImportsMainApp() {
        val rule: ArchRule = noClasses()
            .that().resideInAPackage("com.companion2.module..")
            .should().dependOnClassesThat().resideInAPackage("com.companionapp..")
        rule.check(classes)
    }

    @Test
    fun contractRule_noAndroidImports() {
        val rule: ArchRule = noClasses()
            .that().resideInAPackage("com.companion2.module..")
            .should().dependOnClassesThat().resideInAnyPackage("android..", "androidx..")
        rule.check(classes)
    }

    @Test
    fun variantIsolationRule_noFileStorageOutsideStore() {
        val violations = classes.filter { c ->
            c.packageName == "com.companion2.module" &&
                !c.name.endsWith("Test") && // production classes only
                c.name != "com.companion2.module.ModuleStore" &&
                c.name != "com.companion2.module.InMemoryModuleStore" &&
                c.directDependenciesFromSelf.any { it.targetClass.name == "java.io.File" }
        }
        assertTrue(violations.isEmpty(), "classes depending on java.io.File outside the store: ${violations.map { it.name }}")
    }

    @Test
    fun contractRule_digestTypeHasNoTextFields() {
        val digestClass = DigestV3::class.java
        val forbiddenTypes = setOf(String::class.java, CharSequence::class.java, ByteArray::class.java)
        digestClass.declaredFields.forEach { field ->
            assertTrue(!forbiddenTypes.contains(field.type), "DigestV3 contains forbidden field ${field.name} of type ${field.type}")
        }
    }
}