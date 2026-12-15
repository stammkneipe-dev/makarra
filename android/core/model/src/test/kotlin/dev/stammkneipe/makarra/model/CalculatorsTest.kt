package dev.stammkneipe.makarra.model

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.double
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** The shared vectors (issue #290): `data/calculators-vectors.json`, read by TS and Swift too. */
class CalculatorsTest {
    @Test
    fun sharedVectors() {
        val root = Json.parseToJsonElement(vectorsFile().readText()).jsonObject
        val vectors = root.getValue("vectors").jsonArray
        assertTrue(vectors.isNotEmpty())
        for (element in vectors) {
            val vector = element.jsonObject
            val name = vector.getValue("name").jsonPrimitive.content
            val inputs = vector.getValue("inputs").jsonObject
            val result =
                Calculators.calculate(
                    Calculators.Inputs(
                        sex =
                            when (inputs.getValue("sex").jsonPrimitive.content) {
                                "female" -> Calculators.Sex.Female
                                else -> Calculators.Sex.Male
                            },
                        ageYears = inputs.getValue("ageYears").jsonPrimitive.double,
                        bodyWeightKg = inputs.getValue("bodyWeightKg").jsonPrimitive.double,
                        heightCm = inputs.getValue("heightCm").jsonPrimitive.double,
                        liftKg = inputs.getValue("liftKg").jsonPrimitive.double,
                    ),
                )
            assertEquals(expected(vector.getValue("expected").jsonObject), result, "vector $name")
        }
    }

    /** Solvetutor's worked Wilks example: denominator 749.0643138741 at 83 kg. */
    @Test
    fun wilksPublishedExample() {
        val score = Calculators.wilks(liftKg = 500.0, bodyWeightKg = 83.0, sex = Calculators.Sex.Male)
        assertEquals(333.75, Calculators.round2(score))
    }

    @Test
    fun validationNamesEveryBadField() {
        val inputs =
            Calculators.Inputs(
                sex = Calculators.Sex.Female,
                ageYears = 13.0,
                bodyWeightKg = 25.0,
                heightCm = 300.0,
                liftKg = 700.0,
            )
        assertEquals(
            Calculators.Result.Invalid(
                listOf(
                    Calculators.Field.BodyWeightKg,
                    Calculators.Field.HeightCm,
                    Calculators.Field.AgeYears,
                    Calculators.Field.LiftKg,
                ),
            ),
            Calculators.calculate(inputs),
        )
    }

    private fun expected(json: JsonObject): Calculators.Result =
        when (json.getValue("kind").jsonPrimitive.content) {
            "invalid" ->
                Calculators.Result.Invalid(
                    json.getValue("fields").jsonArray.map { field(it.jsonPrimitive.content) },
                )
            else ->
                Calculators.Result.Ok(
                    bmi = json.getValue("bmi").jsonPrimitive.double,
                    bodyFatPercent = json.getValue("bodyFatPercent").jsonPrimitive.double,
                    ffmi = json.getValue("ffmi").jsonPrimitive.double,
                    normalizedFfmi = json.getValue("normalizedFfmi").jsonPrimitive.double,
                    wilks = json.getValue("wilks").jsonPrimitive.double,
                    dots = json.getValue("dots").jsonPrimitive.double,
                )
        }

    private fun field(name: String): Calculators.Field =
        when (name) {
            "bodyWeightKg" -> Calculators.Field.BodyWeightKg
            "heightCm" -> Calculators.Field.HeightCm
            "ageYears" -> Calculators.Field.AgeYears
            "liftKg" -> Calculators.Field.LiftKg
            else -> error("unknown field $name")
        }

    private fun vectorsFile(): File {
        var dir: File? = File("").absoluteFile
        while (dir != null) {
            val candidate = File(dir, "data/calculators-vectors.json")
            if (candidate.isFile) return candidate
            dir = dir.parentFile
        }
        error("calculators-vectors.json not found above ${File("").absolutePath}")
    }
}
