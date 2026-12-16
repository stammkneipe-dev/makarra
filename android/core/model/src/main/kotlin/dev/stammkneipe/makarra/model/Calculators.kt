package dev.stammkneipe.makarra.model

/**
 * The small calculators next to e1RM (issue #290): a 1:1 port of `src/domain/one-rep-max.ts`.
 *
 * BMI is kg/m². Body fat is Deurenberg 1991 (`1.2·BMI + 0.23·age − 10.8·sex − 5.4`, clamped to
 * 2–60 %), FFMI is Kouri 1995 normalized to 1.80 m with 6.1 per meter, Wilks is the original 1994
 * polynomial (scale 500) and DOTS the Konertz/BVDK 2019 polynomial (scale 500), each with its
 * published bodyweight clamp. Horner order and two-decimal rounding match the TS and Swift ports;
 * `data/calculators-vectors.json` pins all three.
 */
object Calculators {
    enum class Sex { Male, Female }

    enum class Field(
        val range: ClosedFloatingPointRange<Double>,
    ) {
        BodyWeightKg(BODY_WEIGHT_RANGE),
        HeightCm(HEIGHT_RANGE),
        AgeYears(AGE_RANGE),
        LiftKg(LIFT_RANGE),
    }

    data class Inputs(
        val sex: Sex,
        val ageYears: Double,
        val bodyWeightKg: Double,
        val heightCm: Double,
        val liftKg: Double,
    )

    sealed interface Result {
        data class Invalid(
            val fields: List<Field>,
        ) : Result

        data class Ok(
            val bmi: Double,
            val bodyFatPercent: Double,
            val ffmi: Double,
            val normalizedFfmi: Double,
            val wilks: Double,
            val dots: Double,
        ) : Result
    }

    private const val BODY_WEIGHT_MIN_KG = 30.0
    private const val BODY_WEIGHT_MAX_KG = 300.0
    private const val HEIGHT_MIN_CM = 100.0
    private const val HEIGHT_MAX_CM = 250.0
    private const val AGE_MIN_YEARS = 14.0
    private const val AGE_MAX_YEARS = 100.0
    private const val LIFT_MIN_KG = 1.0
    private const val LIFT_MAX_KG = 600.0

    private val BODY_WEIGHT_RANGE = BODY_WEIGHT_MIN_KG..BODY_WEIGHT_MAX_KG
    private val HEIGHT_RANGE = HEIGHT_MIN_CM..HEIGHT_MAX_CM
    private val AGE_RANGE = AGE_MIN_YEARS..AGE_MAX_YEARS
    private val LIFT_RANGE = LIFT_MIN_KG..LIFT_MAX_KG

    // Deurenberg 1991 body fat.
    private const val BF_BMI = 1.2
    private const val BF_AGE = 0.23
    private const val BF_SEX = 10.8
    private const val BF_OFFSET = 5.4
    private const val BF_MIN = 2.0
    private const val BF_MAX = 60.0

    // Kouri 1995 FFMI normalization to 1.80 m.
    private const val FFMI_REFERENCE_HEIGHT_M = 1.8
    private const val FFMI_HEIGHT_FACTOR = 6.1

    private const val SCALE = 500.0
    private const val PERCENT = 100.0

    // Original Wilks (1994), largest coefficient first, and its published bodyweight clamp.
    private const val WILKS_MALE_A = -216.0475144
    private const val WILKS_MALE_B = 16.2606339
    private const val WILKS_MALE_C = -0.002388645
    private const val WILKS_MALE_D = -0.00113732
    private const val WILKS_MALE_E = 7.01863e-6
    private const val WILKS_MALE_F = -1.291e-8
    private const val WILKS_MALE_MIN_KG = 40.0
    private const val WILKS_MALE_MAX_KG = 201.9

    private const val WILKS_FEMALE_A = 594.31747775582
    private const val WILKS_FEMALE_B = -27.23842536447
    private const val WILKS_FEMALE_C = 0.82112226871
    private const val WILKS_FEMALE_D = -0.00930733913
    private const val WILKS_FEMALE_E = 4.731582e-5
    private const val WILKS_FEMALE_F = -9.054e-8
    private const val WILKS_FEMALE_MIN_KG = 26.51
    private const val WILKS_FEMALE_MAX_KG = 154.53

    // DOTS (Konertz/BVDK 2019), largest coefficient first, and its published bodyweight clamp.
    private const val DOTS_MALE_A = -307.75076
    private const val DOTS_MALE_B = 24.0900756
    private const val DOTS_MALE_C = -0.1918759221
    private const val DOTS_MALE_D = 0.0007391293
    private const val DOTS_MALE_E = -0.000001093
    private const val DOTS_MALE_MIN_KG = 40.0
    private const val DOTS_MALE_MAX_KG = 210.0

    private const val DOTS_FEMALE_A = -57.96288
    private const val DOTS_FEMALE_B = 13.6175032
    private const val DOTS_FEMALE_C = -0.1126655495
    private const val DOTS_FEMALE_D = 0.0005158568
    private const val DOTS_FEMALE_E = -0.0000010706
    private const val DOTS_FEMALE_MIN_KG = 40.0
    private const val DOTS_FEMALE_MAX_KG = 150.0

    fun round2(value: Double): Double = Math.round(value * PERCENT) / PERCENT

    /** c0 + x(c1 + x(c2 + …)), the same order as the TS `reduceRight`. */
    private fun horner(
        x: Double,
        coefficients: List<Double>,
    ): Double = coefficients.foldRight(0.0) { coefficient, sum -> coefficient + x * sum }

    fun heightMetres(heightCm: Double): Double = heightCm / PERCENT

    fun bmi(
        weightKg: Double,
        heightCm: Double,
    ): Double {
        val height = heightMetres(heightCm)
        return weightKg / (height * height)
    }

    fun bodyFatPercent(
        bmi: Double,
        ageYears: Double,
        sex: Sex,
    ): Double {
        val sexFactor = if (sex == Sex.Male) 1.0 else 0.0
        val estimate = BF_BMI * bmi + BF_AGE * ageYears - BF_SEX * sexFactor - BF_OFFSET
        return estimate.coerceIn(BF_MIN, BF_MAX)
    }

    fun ffmi(
        weightKg: Double,
        heightCm: Double,
        bodyFat: Double,
    ): Double {
        val height = heightMetres(heightCm)
        val fatFreeMass = weightKg * (1 - bodyFat / PERCENT)
        return fatFreeMass / (height * height)
    }

    fun normalizedFfmi(
        ffmi: Double,
        heightCm: Double,
    ): Double = ffmi + FFMI_HEIGHT_FACTOR * (FFMI_REFERENCE_HEIGHT_M - heightMetres(heightCm))

    /** Original Wilks (1994), scale 500, bodyweight clamped to the published range. */
    fun wilks(
        liftKg: Double,
        bodyWeightKg: Double,
        sex: Sex,
    ): Double {
        val weight: Double
        val denominator: Double
        when (sex) {
            Sex.Male -> {
                weight = bodyWeightKg.coerceIn(WILKS_MALE_MIN_KG, WILKS_MALE_MAX_KG)
                denominator =
                    horner(
                        weight,
                        listOf(WILKS_MALE_A, WILKS_MALE_B, WILKS_MALE_C, WILKS_MALE_D, WILKS_MALE_E, WILKS_MALE_F),
                    )
            }
            Sex.Female -> {
                weight = bodyWeightKg.coerceIn(WILKS_FEMALE_MIN_KG, WILKS_FEMALE_MAX_KG)
                denominator =
                    horner(
                        weight,
                        listOf(
                            WILKS_FEMALE_A,
                            WILKS_FEMALE_B,
                            WILKS_FEMALE_C,
                            WILKS_FEMALE_D,
                            WILKS_FEMALE_E,
                            WILKS_FEMALE_F,
                        ),
                    )
            }
        }
        return liftKg / denominator * SCALE
    }

    /** DOTS (Konertz/BVDK 2019), scale 500, bodyweight clamped to the published range. */
    fun dots(
        liftKg: Double,
        bodyWeightKg: Double,
        sex: Sex,
    ): Double {
        val weight: Double
        val denominator: Double
        when (sex) {
            Sex.Male -> {
                weight = bodyWeightKg.coerceIn(DOTS_MALE_MIN_KG, DOTS_MALE_MAX_KG)
                denominator = horner(weight, listOf(DOTS_MALE_A, DOTS_MALE_B, DOTS_MALE_C, DOTS_MALE_D, DOTS_MALE_E))
            }
            Sex.Female -> {
                weight = bodyWeightKg.coerceIn(DOTS_FEMALE_MIN_KG, DOTS_FEMALE_MAX_KG)
                denominator =
                    horner(weight, listOf(DOTS_FEMALE_A, DOTS_FEMALE_B, DOTS_FEMALE_C, DOTS_FEMALE_D, DOTS_FEMALE_E))
            }
        }
        return liftKg / denominator * SCALE
    }

    fun calculate(inputs: Inputs): Result {
        val fields = mutableListOf<Field>()
        if (inputs.bodyWeightKg !in BODY_WEIGHT_RANGE) fields.add(Field.BodyWeightKg)
        if (inputs.heightCm !in HEIGHT_RANGE) fields.add(Field.HeightCm)
        if (inputs.ageYears !in AGE_RANGE) fields.add(Field.AgeYears)
        if (inputs.liftKg !in LIFT_RANGE) fields.add(Field.LiftKg)
        if (fields.isNotEmpty()) return Result.Invalid(fields)

        val bmiValue = bmi(inputs.bodyWeightKg, inputs.heightCm)
        val bodyFat = bodyFatPercent(bmiValue, inputs.ageYears, inputs.sex)
        val ffmiValue = ffmi(inputs.bodyWeightKg, inputs.heightCm, bodyFat)

        return Result.Ok(
            bmi = round2(bmiValue),
            bodyFatPercent = round2(bodyFat),
            ffmi = round2(ffmiValue),
            normalizedFfmi = round2(normalizedFfmi(ffmiValue, inputs.heightCm)),
            wilks = round2(wilks(inputs.liftKg, inputs.bodyWeightKg, inputs.sex)),
            dots = round2(dots(inputs.liftKg, inputs.bodyWeightKg, inputs.sex)),
        )
    }
}
