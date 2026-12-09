package com.example.expense_tracker.domain.model

data class Category(
    val id: String,
    val name: String,
    val iconName: String = "category",
    val isBuiltin: Boolean = false,
    val userId: String? = null,
    val createdAt: Long,
    val updatedAt: Long,
    val deletedAt: Long? = null
)

data class CategoryOption(
    val id: String? = null,
    val name: String,
    val iconName: String = "category",
    val usageCount: Int = 0,
    val isBuiltin: Boolean = false
)