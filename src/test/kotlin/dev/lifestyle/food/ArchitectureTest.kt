package dev.lifestyle.food

import com.tngtech.archunit.core.importer.ClassFileImporter
import com.tngtech.archunit.core.importer.ImportOption
import com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses
import kotlin.test.Test

/** ADR-019: Food and Shopping share a deployable, not their insides, so Shopping can move out later. */
class ArchitectureTest {

	private val classes = ClassFileImporter().withImportOption(ImportOption.DoNotIncludeTests()).importPackages("dev.lifestyle.food")

	@Test
	fun `Food uses only Shopping's api package`() {
		noClasses().that().resideInAPackage("..food.kitchen..")
			.should().dependOnClassesThat().resideInAPackage("..food.shopping")
			.check(classes)
	}

	@Test
	fun `Shopping does not know Food`() {
		noClasses().that().resideInAPackage("..food.shopping..")
			.should().dependOnClassesThat().resideInAPackage("..food.kitchen..")
			.check(classes)
	}
}
