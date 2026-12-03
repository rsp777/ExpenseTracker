package com.tracker.expensetracker.data.backup

import com.tracker.expensetracker.data.local.entity.BudgetEntity
import com.tracker.expensetracker.data.local.entity.CategoryEntity
import com.tracker.expensetracker.data.local.entity.ExpenseEntity
import com.tracker.expensetracker.data.local.entity.RecurringExpenseEntity
import com.tracker.expensetracker.domain.model.BudgetAlertThresholds
import com.tracker.expensetracker.domain.model.RecurrenceCadence
import com.tracker.expensetracker.domain.model.AppCurrency
import com.tracker.expensetracker.domain.model.CustomAppTheme
import com.tracker.expensetracker.domain.model.ExpenseCategory
import com.tracker.expensetracker.domain.model.ThemeMode
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import org.json.JSONTokener
import java.io.IOException
import java.time.LocalDate
import java.time.format.DateTimeParseException
import java.util.Base64

internal class InvalidBackupException : IOException()
internal class UnsupportedBackupVersionException : IOException()
internal class BackupTooLargeException : IOException()

internal object BackupCodec {
    const val MAX_DOCUMENT_BYTES = 16 * 1024 * 1024
    private const val FORMAT = "expense-tracker-backup"
    const val LEGACY_VERSION = 1
    const val VERSION = 2
    private val scheduleId = Regex("[0-9a-f]{32}")

    fun encode(snapshot: BackupSnapshot, password: CharArray): ByteArray {
        val version = snapshot.formatVersion
        require(version == LEGACY_VERSION || version == VERSION)
        val settings = JSONObject()
            .put("currency", snapshot.preferences.currency.code)
            .put("theme", snapshot.preferences.theme.id)
            .put("themeMode", snapshot.preferences.themeMode.name)
        val payloadObject = JSONObject()
            .put("expenses", snapshot.expenses.toJson(::expenseToJson))
            .put("categories", snapshot.categories.toJson { categoryToJson(it.toDomainModel()) })
            .put("budgets", snapshot.budgets.toJson {
                JSONObject().put("scopeId", it.scopeId).put("amount", it.amount)
            })
            .put("preferences", settings)
        if (version == VERSION) {
            settings.put("nearLimitPercent", snapshot.preferences.thresholds.nearLimitPercent)
                .put("limitPercent", snapshot.preferences.thresholds.limitPercent)
            payloadObject.put("schedules", snapshot.schedules.toJson(::scheduleToJson))
        }
        val payload = payloadObject.toString().toByteArray(Charsets.UTF_8)
        val encrypted = try {
            if (payload.size > MAX_DOCUMENT_BYTES * 3 / 4) throw BackupTooLargeException()
            BackupEncryption.encrypt(payload, password, version)
        } finally {
            payload.fill(0)
        }
        val encoder = Base64.getEncoder()
        return JSONObject()
            .put("format", FORMAT)
            .put("version", version)
            .put("salt", encoder.encodeToString(encrypted.salt))
            .put("iv", encoder.encodeToString(encrypted.iv))
            .put("ciphertext", encoder.encodeToString(encrypted.ciphertext))
            .toString().toByteArray(Charsets.UTF_8).also {
                if (it.size > MAX_DOCUMENT_BYTES) throw BackupTooLargeException()
            }
    }

    fun decode(document: ByteArray, password: CharArray): BackupSnapshot {
        if (document.size > MAX_DOCUMENT_BYTES) throw BackupTooLargeException()
        val (version, encrypted) = validate {
            val envelope = parseObject(document)
            require(envelope.string("format") == FORMAT)
            val formatVersion = envelope.integer("version")
            if (formatVersion != LEGACY_VERSION.toLong() && formatVersion != VERSION.toLong()) {
                throw UnsupportedBackupVersionException()
            }
            val decoder = Base64.getDecoder()
            val salt = decoder.decode(envelope.string("salt"))
            val iv = decoder.decode(envelope.string("iv"))
            val ciphertext = decoder.decode(envelope.string("ciphertext"))
            require(salt.size == BackupEncryption.SALT_BYTES)
            require(iv.size == BackupEncryption.IV_BYTES)
            require(ciphertext.size > 16)
            formatVersion.toInt() to BackupEncryption.Encrypted(salt, iv, ciphertext)
        }
        val payload = BackupEncryption.decrypt(encrypted, password, version)
        return try {
            validate { decodePayload(parseObject(payload), version) }
        } finally {
            payload.fill(0)
        }
    }

    private fun decodePayload(json: JSONObject, version: Int): BackupSnapshot {
        val expenses = json.getJSONArray("expenses").mapObjects(::expenseFromJson)
        val categories = json.getJSONArray("categories").mapObjects {
            CategoryEntity.fromDomainModel(categoryFromJson(it))
        }
        val budgets = json.getJSONArray("budgets").mapObjects {
            val scopeId = it.string("scopeId")
            // The overall budget is stored with an empty scope ID.
            require(scopeId.isEmpty() || scopeId.isNotBlank())
            BudgetEntity(scopeId, it.positiveAmount())
        }
        require(expenses.map { it.id }.distinct().size == expenses.size)
        require(categories.map { normalizedId(it.id) }.distinct().size == categories.size)
        require(budgets.map { normalizedId(it.scopeId) }.distinct().size == budgets.size)

        val schedules = if (version == VERSION) json.getJSONArray("schedules").mapObjects(::scheduleFromJson)
            else emptyList()
        if (version == VERSION) {
            require(schedules.map { it.rule.backupId }.distinct().size == schedules.size)
            val known = ExpenseCategory.DEFAULT_CATEGORIES.mapTo(hashSetOf()) { normalizedId(it.id) }
            categories.forEach { known.add(normalizedId(it.id)) }
            require(expenses.all { normalizedId(it.category.id) in known })
            require(schedules.all { normalizedId(it.rule.category.id) in known })
            require(budgets.all { it.scopeId.isEmpty() || normalizedId(it.scopeId) in known })
        }

        val settings = json.getJSONObject("preferences")
        val currency = settings.string("currency")
        val theme = settings.string("theme")
        val themeMode = settings.string("themeMode")
        val preferences = BackupPreferences(
            currency = requireNotNull(AppCurrency.SUPPORTED_CURRENCIES.find { it.code == currency }),
            theme = requireNotNull(CustomAppTheme.entries.find { it.id == theme }),
            themeMode = requireNotNull(ThemeMode.entries.find { it.name == themeMode }),
            thresholds = if (version == VERSION) {
                val near = settings.integer("nearLimitPercent").also { require(it in 1..100) }
                val limit = settings.integer("limitPercent").also { require(it in 1..100) }
                BudgetAlertThresholds(near.toInt(), limit.toInt())
            } else BudgetAlertThresholds(),
        )
        return BackupSnapshot(expenses, categories, budgets, preferences, schedules, version)
    }

    private fun scheduleToJson(schedule: BackupSchedule): JSONObject {
        val rule = schedule.rule
        return JSONObject()
            .put("backupId", rule.backupId)
            .put("title", rule.title)
            .put("amount", rule.amount)
            .put("category", categoryToJson(rule.category))
            .put("startDate", rule.startDate.toString())
            .put("notes", rule.notes)
            .put("cadence", rule.cadence)
            .put("nextDate", rule.nextDate.toString())
            .put("lastPostedDate", rule.lastPostedDate?.toString() ?: JSONObject.NULL)
            .put("paused", rule.paused)
            .put("endDate", rule.endDate?.toString() ?: JSONObject.NULL)
            .put("occurrences", JSONArray(schedule.occurrences.map { it.toString() }))
    }

    private fun scheduleFromJson(json: JSONObject): BackupSchedule {
        val start = recurringDate(json.string("startDate"))
        val next = recurringDate(json.string("nextDate"))
        val last = json.optionalRecurringDate("lastPostedDate")
        val end = json.optionalRecurringDate("endDate")
        val cadence = RecurrenceCadence.valueOf(json.string("cadence"))
        require(next >= start && (end == null || end >= start))
        require(last == null || next > last)
        require(cadence.firstOnOrAfter(start, next) == next)

        val history = json.getJSONArray("occurrences")
        val occurrences = List(history.length()) { index ->
            val value = history.get(index) as? String ?: throw InvalidBackupException()
            recurringDate(value)
        }
        require(occurrences.distinct().size == occurrences.size)
        require(occurrences.all { last != null && it <= last })
        val rule = RecurringExpenseEntity(
            title = json.nonBlank("title"),
            amount = json.positiveAmount(),
            category = categoryFromJson(json.getJSONObject("category")),
            startDate = start,
            notes = json.string("notes"),
            cadence = cadence.name,
            nextDate = next,
            lastPostedDate = last,
            paused = json.get("paused") as? Boolean ?: throw InvalidBackupException(),
            endDate = end,
            backupId = json.string("backupId").also { require(scheduleId.matches(it)) },
        )
        return BackupSchedule(rule, occurrences.sorted())
    }

    private fun JSONObject.optionalRecurringDate(key: String): LocalDate? =
        when (val value = get(key)) {
            JSONObject.NULL -> null
            is String -> recurringDate(value)
            else -> throw InvalidBackupException()
        }

    private fun recurringDate(value: String): LocalDate =
        LocalDate.parse(value).also { require(it.year in 1..9999) }

    private fun expenseToJson(expense: ExpenseEntity) = JSONObject()
        .put("id", expense.id)
        .put("title", expense.title)
        .put("amount", expense.amount)
        .put("category", categoryToJson(expense.category))
        .put("date", expense.date.toString())
        .put("notes", expense.notes)

    private fun expenseFromJson(json: JSONObject) = ExpenseEntity(
        id = json.integer("id").also { require(it > 0) },
        title = json.nonBlank("title"),
        amount = json.positiveAmount(),
        category = categoryFromJson(json.getJSONObject("category")),
        date = LocalDate.parse(json.string("date")),
        notes = json.string("notes"),
    )

    private fun categoryToJson(category: ExpenseCategory) = JSONObject()
        .put("id", category.id)
        .put("displayName", category.displayName)
        .put("colorHex", category.colorHex)
        .put("iconName", category.iconName)
        .put("default", category.isDefault)
        .put("archived", category.isArchived)

    private fun categoryFromJson(json: JSONObject) = ExpenseCategory(
        id = json.nonBlank("id"),
        displayName = json.nonBlank("displayName"),
        colorHex = json.integer("colorHex").also { require(it in Int.MIN_VALUE.toLong()..0xFFFFFFFFL) },
        iconName = json.nonBlank("iconName"),
        isDefault = json.get("default") as? Boolean ?: throw InvalidBackupException(),
        isArchived = json.get("archived") as? Boolean ?: throw InvalidBackupException(),
    )

    private fun parseObject(bytes: ByteArray): JSONObject {
        val tokens = BackupJsonTokener(bytes.toString(Charsets.UTF_8))
        val result = tokens.nextValue() as? JSONObject ?: throw InvalidBackupException()
        require(tokens.nextClean() == '\u0000')
        return result
    }

    private class BackupJsonTokener(source: String) : JSONTokener(source) {
        private var depth = 0

        override fun nextValue(): Any? {
            if (depth >= 32) throw InvalidBackupException()
            depth++
            return try {
                super.nextValue()
            } finally {
                depth--
            }
        }
    }

    private fun JSONObject.string(key: String): String =
        get(key) as? String ?: throw InvalidBackupException()

    private fun JSONObject.nonBlank(key: String): String = string(key).also { require(it.isNotBlank()) }

    private fun JSONObject.integer(key: String): Long = when (val value = get(key)) {
        is Int -> value.toLong()
        is Long -> value
        else -> throw InvalidBackupException()
    }

    private fun JSONObject.positiveAmount(): Double =
        (get("amount") as? Number)?.toDouble()?.takeIf { it.isFinite() && it > 0 }
            ?: throw InvalidBackupException()

    private fun <T> List<T>.toJson(transform: (T) -> JSONObject) = JSONArray().apply {
        for (item in this@toJson) put(transform(item))
    }

    private fun <T> JSONArray.mapObjects(transform: (JSONObject) -> T): List<T> =
        List(length()) { transform(getJSONObject(it)) }

    private inline fun <T> validate(parse: () -> T): T {
        try {
            return parse()
        } catch (_: JSONException) {
            throw InvalidBackupException()
        } catch (_: IllegalArgumentException) {
            throw InvalidBackupException()
        } catch (_: DateTimeParseException) {
            throw InvalidBackupException()
        }
    }
}
