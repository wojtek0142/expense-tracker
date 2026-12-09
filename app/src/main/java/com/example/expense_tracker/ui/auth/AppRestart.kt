package com.example.expense_tracker.ui.auth

import android.content.Context
import android.content.Intent
import com.example.expense_tracker.MainActivity

/**
 * Uruchamia aplikację od nowa po zmianie zalogowanego użytkownika.
 * ViewModele ekranów wczytują id użytkownika raz, przy starcie – nowy start
 * gwarantuje, że wszystkie ekrany pokażą dane właściwego konta.
 */
fun Context.restartApp() {
    val intent = Intent(this, MainActivity::class.java).addFlags(
        Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK
    )
    startActivity(intent)
}