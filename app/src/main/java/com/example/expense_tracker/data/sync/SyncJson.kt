package com.example.expense_tracker.data.sync

import com.example.expense_tracker.data.local.entity.BudgetEntity
import com.example.expense_tracker.data.local.entity.CategoryEntity
import com.example.expense_tracker.data.local.entity.ExpenseEntity
import com.example.expense_tracker.data.local.entity.ProductEntity
import com.example.expense_tracker.data.local.entity.RecurringPaymentEntity
import org.json.JSONObject

/*
 * Zamiana encji Room <-> JSON. Nazwy pól są identyczne jak kolumny w Room
 * i w tabelach serwera (server/database.py, SYNC_TABLES).
 * Pola isSynced/serverVersion są tylko lokalne i nie są wysyłane.
 */

private fun JSONObject.putNullable(key: String, value: Any?): JSONObject =
    put(key, value ?: JSONObject.NULL)

private fun JSONObject.longOrNull(key: String): Long? = if (isNull(key)) null else getLong(key)
private fun JSONObject.stringOrNull(key: String): String? = if (isNull(key)) null else getString(key)

// ---------- kategorie ----------
fun CategoryEntity.toJson(): JSONObject = JSONObject()
    .put("id", id)
    .put("name", name)
    .put("iconName", iconName)
    .put("is_builtin", is_builtin)
    .putNullable("user_id", user_id)
    .put("createdAt", createdAt)
    .put("updatedAt", updatedAt)
    .putNullable("deletedAt", deletedAt)

fun JSONObject.toCategoryEntity(): CategoryEntity = CategoryEntity(
    id = getString("id"),
    name = getString("name"),
    iconName = optString("iconName", "category"),
    is_builtin = optBoolean("is_builtin", false),
    user_id = stringOrNull("user_id"),
    createdAt = getLong("createdAt"),
    updatedAt = getLong("updatedAt"),
    deletedAt = longOrNull("deletedAt"),
    isSynced = true
)

// ---------- produkty ----------
fun ProductEntity.toJson(): JSONObject = JSONObject()
    .put("id", id)
    .put("name", name)
    .put("name_key", name_key)
    .put("user_id", user_id)
    .put("category_id", category_id)
    .put("createdAt", createdAt)
    .put("updatedAt", updatedAt)
    .putNullable("deletedAt", deletedAt)

fun JSONObject.toProductEntity(): ProductEntity = ProductEntity(
    id = getString("id"),
    name = getString("name"),
    name_key = getString("name_key"),
    user_id = getString("user_id"),
    category_id = getString("category_id"),
    createdAt = getLong("createdAt"),
    updatedAt = getLong("updatedAt"),
    deletedAt = longOrNull("deletedAt"),
    isSynced = true
)

// ---------- wydatki ----------
fun ExpenseEntity.toJson(): JSONObject = JSONObject()
    .put("id", id)
    .put("product_id", product_id)
    .put("user_id", user_id)
    .put("quantity", quantity.toDouble())
    .put("amount", amount)
    .put("date", date)
    .put("createdAt", createdAt)
    .put("updatedAt", updatedAt)
    .putNullable("deletedAt", deletedAt)

fun JSONObject.toExpenseEntity(): ExpenseEntity = ExpenseEntity(
    id = getString("id"),
    product_id = getString("product_id"),
    user_id = getString("user_id"),
    quantity = getDouble("quantity").toFloat(),
    amount = getLong("amount"),
    date = getLong("date"),
    createdAt = getLong("createdAt"),
    updatedAt = getLong("updatedAt"),
    deletedAt = longOrNull("deletedAt"),
    isSynced = true
)

// ---------- budżety ----------
fun BudgetEntity.toJson(): JSONObject = JSONObject()
    .put("user_id", user_id)
    .put("month", month)
    .put("amount", amount)
    .put("updatedAt", updatedAt)
    .putNullable("deletedAt", deletedAt)

fun JSONObject.toBudgetEntity(): BudgetEntity = BudgetEntity(
    user_id = getString("user_id"),
    month = getString("month"),
    amount = getLong("amount"),
    updatedAt = getLong("updatedAt"),
    deletedAt = longOrNull("deletedAt")
)

// ---------- opłaty cykliczne ----------
fun RecurringPaymentEntity.toJson(): JSONObject = JSONObject()
    .put("id", id)
    .put("user_id", user_id)
    .put("category_id", category_id)
    .put("name", name)
    .put("amount", amount)
    .put("frequency", frequency)
    .put("start_date", start_date)
    .put("next_due_date", next_due_date)
    .putNullable("last_paid_date", last_paid_date)
    .put("createdAt", createdAt)
    .put("updatedAt", updatedAt)
    .putNullable("deletedAt", deletedAt)

fun JSONObject.toRecurringPaymentEntity(): RecurringPaymentEntity = RecurringPaymentEntity(
    id = getString("id"),
    user_id = getString("user_id"),
    category_id = getString("category_id"),
    name = getString("name"),
    amount = getLong("amount"),
    frequency = getString("frequency"),
    start_date = getLong("start_date"),
    next_due_date = getLong("next_due_date"),
    last_paid_date = longOrNull("last_paid_date"),
    createdAt = getLong("createdAt"),
    updatedAt = getLong("updatedAt"),
    deletedAt = longOrNull("deletedAt"),
    isSynced = true
)