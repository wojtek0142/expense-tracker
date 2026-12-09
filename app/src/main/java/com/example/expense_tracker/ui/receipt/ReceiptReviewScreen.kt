package com.example.expense_tracker.ui.receipt

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.CalendarToday
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.expense_tracker.domain.model.CategoryOption
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.TimeZone

private val PL = Locale("pl", "PL")
private fun zl(value: Double) = "${"%.2f".format(PL, value)} zł"

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ReceiptReviewScreen(
    viewModel: ReceiptReviewViewModel = hiltViewModel(),
    onNavigateBack: () -> Unit = {},
    onSaved: () -> Unit = {}
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    var showDatePicker by remember { mutableStateOf(false) }
    var showDiscardDialog by remember { mutableStateOf(false) }

    LaunchedEffect(state.isSaved) {
        if (state.isSaved) onSaved()
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text("Sprawdź paragon", fontWeight = FontWeight.Bold)
                        Text(
                            text = "Popraw to, co zostało źle odczytane",
                            fontSize = 12.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                },
                navigationIcon = {
                    IconButton(onClick = onNavigateBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Wróć do zdjęcia")
                    }
                },
                actions = {
                    if (state.hasDraft) {
                        TextButton(onClick = { showDiscardDialog = true }) {
                            Text("Odrzuć", color = MaterialTheme.colorScheme.error)
                        }
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background,
                    titleContentColor = MaterialTheme.colorScheme.onBackground
                )
            )
        },
        bottomBar = {
            if (state.hasDraft && !state.isLoading) {
                SaveBar(
                    count = state.expensesToSave,
                    total = state.totalToSave,
                    isSaving = state.isSaving,
                    errorMessage = state.errorMessage,
                    onSave = viewModel::save
                )
            }
        },
        containerColor = MaterialTheme.colorScheme.background
    ) { innerPadding ->
        when {
            state.isLoading -> Box(
                Modifier.fillMaxSize().padding(innerPadding),
                contentAlignment = Alignment.Center
            ) { CircularProgressIndicator() }

            !state.hasDraft -> NoDraftContent(
                modifier = Modifier.padding(innerPadding),
                onNavigateBack = onNavigateBack
            )

            else -> LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                if (state.aiModel != null || state.aiNote != null) {
                    item(key = "ai_banner") { AiBanner(aiModel = state.aiModel, note = state.aiNote) }
                }

                item(key = "summary") {
                    ReceiptSummaryCard(
                        storeName = state.storeName,
                        date = state.date,
                        receiptTotal = state.receiptTotal,
                        itemsTotal = state.itemsTotal,
                        mismatch = state.totalMismatch,
                        onStoreNameChange = viewModel::onStoreNameChange,
                        onDateClick = { showDatePicker = true }
                    )
                }

                item(key = "aggregate_toggle") {
                    AggregateToggleCard(
                        checked = state.aggregate,
                        itemsCount = state.items.size,
                        onCheckedChange = viewModel::onAggregateToggle
                    )
                }

                if (state.aggregate) {
                    item(key = "aggregate_form") {
                        AggregateExpenseCard(
                            name = state.aggregateName,
                            amount = state.aggregateAmount,
                            amountFromReceipt = state.receiptTotal != null,
                            categoryName = state.aggregateCategoryName,
                            categories = state.categories,
                            onNameChange = viewModel::onAggregateNameChange,
                            onAmountChange = viewModel::onAggregateAmountChange,
                            onCategorySelected = viewModel::onAggregateCategorySelected,
                            modifier = Modifier.animateItem()
                        )
                    }
                } else {
                    itemsSection(state, viewModel)
                }

                if (state.rawText.isNotEmpty()) {
                    item(key = "raw_text") { RawTextCard(state.rawText) }
                }
            }
        }
    }

    if (showDatePicker) {
        ReceiptDatePicker(
            date = state.date,
            onDateSelected = viewModel::onDateChange,
            onDismiss = { showDatePicker = false }
        )
    }

    if (showDiscardDialog) {
        AlertDialog(
            onDismissRequest = { showDiscardDialog = false },
            title = { Text("Odrzucić paragon?") },
            text = { Text("Odczytana lista zostanie usunięta, a żaden wydatek nie zostanie dodany.") },
            confirmButton = {
                TextButton(onClick = {
                    showDiscardDialog = false
                    viewModel.discard()
                    onNavigateBack()
                }) { Text("Odrzuć", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = { showDiscardDialog = false }) { Text("Anuluj") } }
        )
    }
}

/** Lista pozycji z paragonu (tryb domyślny – osobny wydatek dla każdej pozycji). */
private fun LazyListScope.itemsSection(state: ReceiptReviewUiState, viewModel: ReceiptReviewViewModel) {
    item(key = "items_header") {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "Pozycje (${state.items.size})",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.weight(1f)
            )
            TextButton(onClick = viewModel::addItem) {
                Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(4.dp))
                Text("Dodaj pozycję")
            }
        }
    }

    if (state.items.isEmpty()) {
        item(key = "empty") {
            Text(
                text = "Nie udało się rozpoznać pozycji na paragonie. " +
                        "Dodaj je ręcznie przyciskiem „Dodaj pozycję” albo wróć i zrób wyraźniejsze zdjęcie.",
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                fontSize = 13.sp,
                modifier = Modifier.padding(vertical = 8.dp)
            )
        }
    }

    items(state.items, key = { it.id }) { item ->
        ReceiptItemCard(
            item = item,
            categories = state.categories,
            highlightInvalid = state.showInvalid && !item.isValid,
            onNameChange = { viewModel.onItemNameChange(item.id, it) },
            onQuantityChange = { viewModel.onItemQuantityChange(item.id, it) },
            onAmountChange = { viewModel.onItemAmountChange(item.id, it) },
            onCategorySelected = { viewModel.onItemCategorySelected(item.id, it) },
            onRemove = { viewModel.removeItem(item.id) },
            modifier = Modifier.animateItem()
        )
    }

}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ReceiptDatePicker(
    date: Long,
    onDateSelected: (Long) -> Unit,
    onDismiss: () -> Unit
) {
    val pickerState = rememberDatePickerState(initialSelectedDateMillis = localDayToUtc(date))
    DatePickerDialog(
        onDismissRequest = onDismiss,
        confirmButton = {
            TextButton(onClick = {
                pickerState.selectedDateMillis?.let { onDateSelected(utcToLocalDay(it)) }
                onDismiss()
            }) { Text("OK") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Anuluj") } }
    ) {
        DatePicker(state = pickerState)
    }
}

@Composable
private fun ReceiptSummaryCard(
    storeName: String,
    date: Long,
    receiptTotal: Double?,
    itemsTotal: Double,
    mismatch: Boolean,
    onStoreNameChange: (String) -> Unit,
    onDateClick: () -> Unit
) {
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
        shape = RoundedCornerShape(20.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(
                    value = storeName,
                    onValueChange = onStoreNameChange,
                    label = { Text("Sklep") },
                    singleLine = true,
                    modifier = Modifier.weight(1f)
                )
                Box(Modifier.weight(0.8f)) {
                    OutlinedTextField(
                        value = SimpleDateFormat("dd.MM.yyyy", PL).format(Date(date)),
                        onValueChange = {},
                        readOnly = true,
                        label = { Text("Data") },
                        trailingIcon = { Icon(Icons.Default.CalendarToday, contentDescription = null) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Box(Modifier.matchParentSize().clickable(onClick = onDateClick))
                }
            }

            // Porównanie sumy pozycji z sumą wydrukowaną na paragonie
            if (receiptTotal != null) {
                val icon = if (mismatch) Icons.Default.Warning else Icons.Default.CheckCircle
                val color = if (mismatch) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary
                val text = if (mismatch) {
                    "Suma pozycji ${zl(itemsTotal)} różni się od sumy z paragonu ${zl(receiptTotal)} " +
                            "(różnica ${zl(kotlin.math.abs(receiptTotal - itemsTotal))}). Sprawdź kwoty."
                } else {
                    "Suma pozycji zgadza się z paragonem: ${zl(receiptTotal)}"
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(icon, contentDescription = null, tint = color, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(text, fontSize = 12.sp, color = color)
                }
            } else {
                Text(
                    text = "Nie odczytano sumy z paragonu – porównaj kwoty samodzielnie.",
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

/** Przełącznik: osobne wydatki dla pozycji ↔ jeden wydatek na cały paragon. */
@Composable
private fun AggregateToggleCard(
    checked: Boolean,
    itemsCount: Int,
    onCheckedChange: (Boolean) -> Unit
) {
    Card(
        colors = CardDefaults.cardColors(
            containerColor = if (checked) MaterialTheme.colorScheme.secondaryContainer
            else MaterialTheme.colorScheme.surfaceContainerHigh
        ),
        shape = RoundedCornerShape(16.dp),
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onCheckedChange(!checked) }
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(Modifier.weight(1f)) {
                Text(
                    text = "Jeden wydatek",
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = if (checked) {
                        "Cały paragon zostanie zapisany jako jeden wydatek z kwotą z paragonu"
                    } else {
                        "Połącz $itemsCount ${pozycjeLabel(itemsCount)} w jeden wydatek, np. „Zakupy”"
                    },
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Spacer(Modifier.width(12.dp))
            Switch(checked = checked, onCheckedChange = onCheckedChange)
        }
    }
}

private fun pozycjeLabel(n: Int): String = when {
    n == 1 -> "pozycję"
    n % 10 in 2..4 && n % 100 !in 12..14 -> "pozycje"
    else -> "pozycji"
}

/** Formularz zbiorczego wydatku: nazwa (domyślnie "Zakupy"), kwota z paragonu, kategoria. */
@Composable
private fun AggregateExpenseCard(
    name: String,
    amount: String,
    amountFromReceipt: Boolean,
    categoryName: String,
    categories: List<CategoryOption>,
    onNameChange: (String) -> Unit,
    onAmountChange: (String) -> Unit,
    onCategorySelected: (CategoryOption) -> Unit,
    modifier: Modifier = Modifier
) {
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
        shape = RoundedCornerShape(16.dp),
        modifier = modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            OutlinedTextField(
                value = name,
                onValueChange = onNameChange,
                label = { Text("Nazwa wydatku") },
                placeholder = { Text(ReceiptReviewUiState.DEFAULT_AGGREGATE_NAME) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            OutlinedTextField(
                value = amount,
                onValueChange = onAmountChange,
                label = { Text("Kwota (zł)") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                supportingText = {
                    Text(
                        if (amountFromReceipt) "Suma odczytana z paragonu"
                        else "Nie odczytano sumy z paragonu – wpisano sumę pozycji, sprawdź ją"
                    )
                },
                isError = !amountFromReceipt,
                modifier = Modifier.fillMaxWidth()
            )
            CategoryPicker(
                selectedName = categoryName,
                fromHistory = false,
                categories = categories,
                onSelected = onCategorySelected
            )
        }
    }
}

@Composable
private fun ReceiptItemCard(
    item: ReceiptItemDraft,
    categories: List<CategoryOption>,
    highlightInvalid: Boolean,
    onNameChange: (String) -> Unit,
    onQuantityChange: (String) -> Unit,
    onAmountChange: (String) -> Unit,
    onCategorySelected: (CategoryOption) -> Unit,
    onRemove: () -> Unit,
    modifier: Modifier = Modifier
) {
    val shape = RoundedCornerShape(16.dp)
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
        shape = shape,
        modifier = modifier
            .fillMaxWidth()
            .then(
                if (highlightInvalid) Modifier.border(1.5.dp, MaterialTheme.colorScheme.error, shape)
                else Modifier
            )
    ) {
        Column(
            modifier = Modifier.padding(start = 12.dp, end = 4.dp, top = 8.dp, bottom = 12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(
                    value = item.name,
                    onValueChange = onNameChange,
                    label = { Text("Nazwa") },
                    singleLine = true,
                    isError = highlightInvalid && item.name.isBlank(),
                    supportingText = if (item.rawName != null) {
                        { Text("Na paragonie: ${item.rawName}") }
                    } else null,
                    modifier = Modifier.weight(1f)
                )
                IconButton(onClick = onRemove) {
                    Icon(Icons.Default.Delete, contentDescription = "Usuń pozycję", tint = MaterialTheme.colorScheme.error)
                }
            }

            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.padding(end = 8.dp)
            ) {
                OutlinedTextField(
                    value = item.quantity,
                    onValueChange = onQuantityChange,
                    label = { Text("Ilość") },
                    singleLine = true,
                    isError = highlightInvalid && (item.quantityValue ?: 0.0) <= 0.0,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    modifier = Modifier.weight(0.7f)
                )
                OutlinedTextField(
                    value = item.amount,
                    onValueChange = onAmountChange,
                    label = { Text("Kwota (zł)") },
                    singleLine = true,
                    isError = highlightInvalid && (item.amountValue ?: 0.0) <= 0.0,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    modifier = Modifier.weight(1f)
                )
            }

            CategoryPicker(
                selectedName = item.categoryName,
                fromHistory = item.categoryFromHistory,
                fromAi = item.categoryFromAi,
                categories = categories,
                onSelected = onCategorySelected,
                modifier = Modifier.padding(end = 8.dp)
            )
        }
    }
}

@Composable
private fun CategoryPicker(
    selectedName: String,
    fromHistory: Boolean,
    categories: List<CategoryOption>,
    fromAi: Boolean = false,
    onSelected: (CategoryOption) -> Unit,
    modifier: Modifier = Modifier
) {
    var expanded by remember { mutableStateOf(false) }
    Box(modifier) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .clip(RoundedCornerShape(10.dp))
                .background(MaterialTheme.colorScheme.surfaceVariant)
                .clickable { expanded = true }
                .padding(horizontal = 12.dp, vertical = 8.dp)
        ) {
            if (fromHistory || fromAi) {
                Icon(
                    if (fromHistory) Icons.Default.History else Icons.Default.AutoAwesome,
                    contentDescription = if (fromHistory) "Kategoria z wcześniejszych zakupów"
                    else "Kategoria podpowiedziana przez AI",
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(16.dp)
                )
                Spacer(Modifier.width(6.dp))
            }
            Text(
                text = selectedName.ifBlank { "Bez kategorii" },
                fontSize = 13.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Icon(
                Icons.Default.ArrowDropDown,
                contentDescription = "Wybierz kategorię",
                tint = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            categories.forEach { option ->
                DropdownMenuItem(
                    text = { Text(option.name) },
                    trailingIcon = {
                        if (option.name == selectedName) Icon(Icons.Default.Check, contentDescription = null)
                    },
                    onClick = {
                        onSelected(option)
                        expanded = false
                    }
                )
            }
        }
    }
}

// Surowy tekst z OCR – pomaga poprawić pozycje, których parser nie rozpoznał
@Composable
private fun RawTextCard(lines: List<String>) {
    var expanded by remember { mutableStateOf(false) }
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
        shape = RoundedCornerShape(16.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { expanded = !expanded }
                    .padding(horizontal = 16.dp, vertical = 12.dp)
            ) {
                Text(
                    text = "Odczytany tekst paragonu",
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f)
                )
                Icon(
                    if (expanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                    contentDescription = if (expanded) "Zwiń" else "Rozwiń"
                )
            }
            AnimatedVisibility(visible = expanded) {
                Text(
                    text = lines.joinToString("\n"),
                    fontFamily = FontFamily.Monospace,
                    fontSize = 11.sp,
                    lineHeight = 15.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 16.dp)
                )
            }
        }
    }
}

@Composable
private fun SaveBar(
    count: Int,
    total: Double,
    isSaving: Boolean,
    errorMessage: String?,
    onSave: () -> Unit
) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        shadowElevation = 8.dp
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            errorMessage?.let {
                Text(it, color = MaterialTheme.colorScheme.error, fontSize = 12.sp)
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Razem", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(zl(total), fontSize = 20.sp, fontWeight = FontWeight.Bold)
                }
                Button(
                    onClick = onSave,
                    enabled = !isSaving && count > 0,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.height(48.dp)
                ) {
                    if (isSaving) {
                        CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                    } else {
                        Icon(Icons.Default.Check, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Dodaj ${countLabel(count)}")
                    }
                }
            }
        }
    }
}

private fun countLabel(n: Int): String = when {
    n == 1 -> "1 wydatek"
    n % 10 in 2..4 && n % 100 !in 12..14 -> "$n wydatki"
    else -> "$n wydatków"
}

@Composable
private fun NoDraftContent(modifier: Modifier, onNavigateBack: () -> Unit) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Text(
            text = "Brak odczytanego paragonu. Zrób zdjęcie i wybierz „Odczytaj paragon”.",
            textAlign = TextAlign.Center,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(Modifier.height(16.dp))
        Button(onClick = onNavigateBack) { Text("Wróć do skanera") }
    }
}

// DatePicker pracuje na północy UTC
private fun localDayToUtc(localMillis: Long): Long {
    val local = Calendar.getInstance().apply { timeInMillis = localMillis }
    return Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply {
        clear()
        set(local.get(Calendar.YEAR), local.get(Calendar.MONTH), local.get(Calendar.DAY_OF_MONTH))
    }.timeInMillis
}

private fun utcToLocalDay(utcMillis: Long): Long {
    val utc = Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply { timeInMillis = utcMillis }
    return Calendar.getInstance().apply {
        clear()
        set(utc.get(Calendar.YEAR), utc.get(Calendar.MONTH), utc.get(Calendar.DAY_OF_MONTH))
    }.timeInMillis
}

/** Informacja, czy listę poprawiło AI, albo dlaczego AI nie zostało użyte. */
@Composable
private fun AiBanner(aiModel: String?, note: String?) {
    val usedAi = aiModel != null
    Card(
        colors = CardDefaults.cardColors(
            containerColor = if (usedAi) MaterialTheme.colorScheme.tertiaryContainer
            else MaterialTheme.colorScheme.surfaceContainerHigh
        ),
        shape = RoundedCornerShape(16.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = if (usedAi) Icons.Default.AutoAwesome else Icons.Default.Warning,
                contentDescription = null,
                tint = if (usedAi) MaterialTheme.colorScheme.onTertiaryContainer
                else MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(20.dp)
            )
            Spacer(Modifier.width(12.dp))
            Column {
                Text(
                    text = if (usedAi) "Nazwy poprawione przez AI" else "AI nie zostało użyte",
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 14.sp
                )
                Text(
                    text = note ?: "Sprawdź pozycje – pod nazwą widać oryginalny tekst z paragonu.",
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}