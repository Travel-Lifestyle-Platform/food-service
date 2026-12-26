package dev.lifestyle.food

import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/** A tiny kolkostruva.bg day: two chains, eggs (category 7), milk (3) and a chocolate that has "мляко" in its name (20). */
val PRICES_ZIP: ByteArray = ByteArrayOutputStream().also { bytes ->
	ZipOutputStream(bytes).use { zip ->
		val header = "\"Населено място\",\"Търговски обект\",\"Наименование на продукта\",\"Код на продукта\",\"Категория\",\"Цена на дребно\",\"Цена в промоция\"\n"
		zip.putNextEntry(ZipEntry("chain-1.csv"))
		zip.write(
			(header +
				"\"68134\",\"Лидл 1 София, \"Цар Симеон\" 28\",\"ЯЙЦА РАЗМЕР М 10БР\",\"1\",\"7\",\"3.20\",\"\"\n" +
				"\"68134\",\"Лидл 1 София\",\"ПРЯСНО МЛЯКО 3% 1Л\",\"4\",\"3\",\"2.19\",\"\"\n").toByteArray(),
		)
		zip.putNextEntry(ZipEntry("chain-2.csv"))
		zip.write(
			(header +
				"\"68134\",\"Била\",\"ЯЙЦА L 10 БР\",\"2\",\"7\",\"3.40\",\"\"\n" +
				"\"68134\",\"Била\",\"ЯЙЦА М 10БР\",\"3\",\"7\",\"3.00\",\"2.80\"\n" +
				"\"68134\",\"Била\",\"ПРЯСНО МЛЯКО 1Л\",\"5\",\"3\",\"2,39\",\"\"\n" +
				"\"68134\",\"Била\",\"ШОКОЛАД С МЛЯКО 100Г\",\"6\",\"20\",\"1.99\",\"\"\n" +
				"\"68134\",\"Била\",\"MILKA ШОКОЛАД 100Г\",\"7\",\"20\",\"2.49\",\"\"\n" +
				"broken line\n").toByteArray(),
		)
	}
}.toByteArray()
