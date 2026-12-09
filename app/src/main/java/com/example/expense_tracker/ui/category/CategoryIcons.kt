package com.example.expense_tracker.ui.category

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AttachMoney
import androidx.compose.material.icons.filled.Category
import androidx.compose.material.icons.filled.ChildCare
import androidx.compose.material.icons.filled.DirectionsCar
import androidx.compose.material.icons.filled.FitnessCenter
import androidx.compose.material.icons.filled.Flight
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.LocalBar
import androidx.compose.material.icons.filled.MedicalServices
import androidx.compose.material.icons.filled.Pets
import androidx.compose.material.icons.filled.PhoneAndroid
import androidx.compose.material.icons.filled.Restaurant
import androidx.compose.material.icons.filled.School
import androidx.compose.material.icons.filled.ShoppingBag
import androidx.compose.material.icons.filled.Subscriptions
import androidx.compose.material.icons.filled.Work
import androidx.compose.ui.graphics.vector.ImageVector

data class CategoryIconItem(
    val key: String,
    val label: String,
    val icon: ImageVector
)

object CategoryIcons {
    val availableIcons: List<CategoryIconItem> = listOf(
        CategoryIconItem("category", "Ogólne", Icons.Default.Category),
        CategoryIconItem("restaurant", "Jedzenie", Icons.Default.Restaurant),
        CategoryIconItem("shopping_bag", "Zakupy", Icons.Default.ShoppingBag),
        CategoryIconItem("directions_car", "Transport", Icons.Default.DirectionsCar),
        CategoryIconItem("home", "Dom", Icons.Default.Home),
        CategoryIconItem("fitness_center", "Sport", Icons.Default.FitnessCenter),
        CategoryIconItem("medical_services", "Zdrowie", Icons.Default.MedicalServices),
        CategoryIconItem("school", "Edukacja", Icons.Default.School),
        CategoryIconItem("flight", "Podróże", Icons.Default.Flight),
        CategoryIconItem("pets", "Zwierzęta", Icons.Default.Pets),
        CategoryIconItem("local_bar", "Rozrywka", Icons.Default.LocalBar),
        CategoryIconItem("work", "Praca", Icons.Default.Work),
        CategoryIconItem("attach_money", "Finanse", Icons.Default.AttachMoney),
        CategoryIconItem("subscriptions", "Usługi", Icons.Default.Subscriptions),
        CategoryIconItem("phone_android", "Telefon", Icons.Default.PhoneAndroid),
        CategoryIconItem("child_care", "Dzieci", Icons.Default.ChildCare)
    )

    fun getIcon(key: String?): ImageVector {
        if (key.isNullOrBlank()) return Icons.Default.Category
        return availableIcons.find { it.key.equals(key, ignoreCase = true) }?.icon
            ?: guessIconFromKey(key)
    }

    private fun guessIconFromKey(key: String): ImageVector {
        val lower = key.lowercase()
        return when {
            "jedzen" in lower || "restaur" in lower -> Icons.Default.Restaurant
            "paliw" in lower || "transport" in lower || "car" in lower -> Icons.Default.DirectionsCar
            "zakup" in lower || "sklep" in lower || "shop" in lower -> Icons.Default.ShoppingBag
            "dom" in lower || "media" in lower || "home" in lower -> Icons.Default.Home
            "subskryp" in lower || "abonament" in lower -> Icons.Default.Subscriptions
            "telefon" in lower || "phone" in lower -> Icons.Default.PhoneAndroid
            "sport" in lower || "silownia" in lower || "fitness" in lower -> Icons.Default.FitnessCenter
            "zdrowie" in lower || "lek" in lower || "med" in lower -> Icons.Default.MedicalServices
            "szkola" in lower || "nauka" in lower -> Icons.Default.School
            "podroz" in lower || "lot" in lower || "flight" in lower -> Icons.Default.Flight
            "pies" in lower || "kot" in lower || "pet" in lower -> Icons.Default.Pets
            "bar" in lower || "piwo" in lower || "pub" in lower -> Icons.Default.LocalBar
            "praca" in lower || "faktura" in lower -> Icons.Default.Work
            "finanse" in lower || "bank" in lower -> Icons.Default.AttachMoney
            "dziec" in lower || "child" in lower -> Icons.Default.ChildCare
            else -> Icons.Default.Category
        }
    }
}
