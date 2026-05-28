package com.example.task6_6

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.Person
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import coil.compose.AsyncImage
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

// ======================================================
// Presentation-слой: ViewModel (StateFlow) + Compose-экраны.
// Зависит только от UseCase из домена.
// ======================================================

// ----- UI state -----

sealed interface ListUiState {
    data object Loading : ListUiState
    data class Success(val items: List<Laureate>) : ListUiState
    data class Error(val message: String) : ListUiState
}

sealed interface DetailUiState {
    data object Loading : DetailUiState
    data class Success(val details: LaureateDetails) : DetailUiState
    data class Error(val message: String) : DetailUiState
}

sealed interface LoginUiState {
    data object Idle : LoginUiState
    data object Loading : LoginUiState
    data object Success : LoginUiState
    data class Error(val message: String) : LoginUiState
}

// ----- ViewModel логина -----

class AuthViewModel : ViewModel() {

    private val _state = MutableStateFlow<LoginUiState>(LoginUiState.Idle)
    val state = _state.asStateFlow()

    fun login(username: String, password: String) {
        if (username.isBlank() || password.isBlank()) {
            _state.value = LoginUiState.Error("Введите логин и пароль")
            return
        }
        _state.value = LoginUiState.Loading
        viewModelScope.launch {
            AppContainer.login(username.trim(), password).fold(
                onSuccess = { _state.value = LoginUiState.Success },
                onFailure = { _state.value = LoginUiState.Error(it.message ?: "Ошибка") },
            )
        }
    }

    fun logout(onDone: () -> Unit) {
        viewModelScope.launch {
            AppContainer.repository.logout()
            onDone()
        }
    }
}

// ----- ViewModel списка лауреатов -----

class LaureatesViewModel(
    private val getLaureates: GetLaureatesUseCase,
) : ViewModel() {

    private val _state = MutableStateFlow<ListUiState>(ListUiState.Loading)
    val state = _state.asStateFlow()

    private val _filter = MutableStateFlow(Filter())
    val filter = _filter.asStateFlow()

    init { load() }

    fun setYear(year: Int?) {
        _filter.update { it.copy(year = year) }
        load()
    }

    fun setCategory(category: String?) {
        _filter.update { it.copy(category = category) }
        load()
    }

    fun retry() = load()

    private fun load() {
        _state.value = ListUiState.Loading
        viewModelScope.launch {
            getLaureates(_filter.value).fold(
                onSuccess = { list ->
                    AppContainer.laureatesCache.clear()
                    list.forEach { AppContainer.laureatesCache[it.id] = it }
                    _state.value = ListUiState.Success(list)
                },
                onFailure = { e ->
                    _state.value = ListUiState.Error(e.message ?: "Неизвестная ошибка")
                }
            )
        }
    }
}

// ----- ViewModel экрана деталки -----

class DetailViewModel(
    private val getDetails: GetLaureateDetailsUseCase,
) : ViewModel() {

    private val _state = MutableStateFlow<DetailUiState>(DetailUiState.Loading)
    val state = _state.asStateFlow()

    fun load(id: String, fallback: Laureate) {
        _state.value = DetailUiState.Loading
        viewModelScope.launch {
            getDetails(id, fallback).fold(
                onSuccess = { _state.value = DetailUiState.Success(it) },
                onFailure = { e -> _state.value = DetailUiState.Error(e.message ?: "Ошибка") }
            )
        }
    }

    fun toggleFavorite(details: LaureateDetails) {
        viewModelScope.launch {
            AppContainer.toggleFavorite(details.prizeId, details.isFavorite).fold(
                onSuccess = {
                    _state.value = DetailUiState.Success(details.copy(isFavorite = !details.isFavorite))
                },
                onFailure = { /* в проде показал бы Snackbar */ }
            )
        }
    }
}

// ----- ViewModel избранного -----

class FavoritesViewModel : ViewModel() {

    private val _state = MutableStateFlow<ListUiState>(ListUiState.Loading)
    val state = _state.asStateFlow()

    fun load() {
        _state.value = ListUiState.Loading
        viewModelScope.launch {
            AppContainer.getFavorites().fold(
                onSuccess = { list ->
                    list.forEach { AppContainer.laureatesCache[it.id] = it }
                    _state.value = ListUiState.Success(list)
                },
                onFailure = { _state.value = ListUiState.Error(it.message ?: "Ошибка") }
            )
        }
    }
}

// ----- Простая фабрика VM, без Hilt -----

private val vmFactory = object : ViewModelProvider.Factory {
    @Suppress("UNCHECKED_CAST")
    override fun <T : ViewModel> create(modelClass: Class<T>): T = when (modelClass) {
        AuthViewModel::class.java -> AuthViewModel() as T
        LaureatesViewModel::class.java -> LaureatesViewModel(AppContainer.getLaureates) as T
        DetailViewModel::class.java -> DetailViewModel(AppContainer.getLaureateDetails) as T
        FavoritesViewModel::class.java -> FavoritesViewModel() as T
        else -> error("Unknown VM: $modelClass")
    }
}

// ----- Навигация (корневой Composable приложения) -----

@Composable
fun NobelApp() {
    val ctx = LocalContext.current
    // Инициализируем AppContainer один раз — там же синхронно загружается токен.
    remember { AppContainer.init(ctx); Unit }

    val navController = rememberNavController()
    val start = if (AppContainer.repository.isLoggedIn()) "list" else "login"

    NavHost(navController = navController, startDestination = start) {
        composable("login") {
            LoginScreen(onLoggedIn = {
                navController.navigate("list") { popUpTo("login") { inclusive = true } }
            })
        }
        composable("list") {
            LaureatesListScreen(
                onOpen = { laureate -> navController.navigate("detail/${laureate.id}") },
                onFavorites = { navController.navigate("favorites") },
                onLogout = {
                    navController.navigate("login") { popUpTo("list") { inclusive = true } }
                }
            )
        }
        composable("detail/{id}") { backStack ->
            val id = backStack.arguments?.getString("id").orEmpty()
            LaureateDetailScreen(
                id = id,
                onBack = { navController.popBackStack() }
            )
        }
        composable("favorites") {
            FavoritesScreen(
                onOpen = { laureate -> navController.navigate("detail/${laureate.id}") },
                onBack = { navController.popBackStack() }
            )
        }
    }
}

// ----- Экран логина -----

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LoginScreen(onLoggedIn: () -> Unit) {
    val vm: AuthViewModel = viewModel(factory = vmFactory)
    val state by vm.state.collectAsState()

    LaunchedEffect(state) {
        if (state is LoginUiState.Success) onLoggedIn()
    }

    var username by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }

    Scaffold(topBar = { TopAppBar(title = { Text("Вход") }) }) { padding ->
        Column(
            modifier = Modifier
                .padding(padding)
                .fillMaxSize()
                .padding(24.dp),
            verticalArrangement = Arrangement.Center,
        ) {
            Text(
                "Nobel Prize",
                style = MaterialTheme.typography.headlineMedium,
                fontWeight = FontWeight.Bold,
            )
            Spacer(Modifier.height(24.dp))
            OutlinedTextField(
                value = username,
                onValueChange = { username = it },
                label = { Text("Логин") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(12.dp))
            OutlinedTextField(
                value = password,
                onValueChange = { password = it },
                label = { Text("Пароль") },
                singleLine = true,
                visualTransformation = PasswordVisualTransformation(),
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(20.dp))
            Button(
                onClick = { vm.login(username, password) },
                enabled = state !is LoginUiState.Loading,
                modifier = Modifier.fillMaxWidth(),
            ) { Text("Войти") }
            Spacer(Modifier.height(16.dp))
            when (val s = state) {
                LoginUiState.Loading ->
                    CircularProgressIndicator(Modifier.align(Alignment.CenterHorizontally))
                is LoginUiState.Error ->
                    Text(s.message, color = MaterialTheme.colorScheme.error)
                else -> Unit
            }
        }
    }
}

// ----- Экран списка -----

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LaureatesListScreen(
    onOpen: (Laureate) -> Unit,
    onFavorites: () -> Unit,
    onLogout: () -> Unit,
) {
    val vm: LaureatesViewModel = viewModel(factory = vmFactory)
    val authVm: AuthViewModel = viewModel(factory = vmFactory)
    val state by vm.state.collectAsState()
    val filter by vm.filter.collectAsState()

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Нобелевские лауреаты") },
                actions = {
                    IconButton(onClick = onFavorites) {
                        Icon(Icons.Filled.Favorite, contentDescription = "Избранное")
                    }
                    TextButton(onClick = { authVm.logout(onLogout) }) { Text("Выйти") }
                }
            )
        }
    ) { padding ->
        Column(Modifier.padding(padding).fillMaxSize()) {
            FiltersBar(
                filter = filter,
                onYearChange = vm::setYear,
                onCategoryChange = vm::setCategory,
            )

            when (val s = state) {
                ListUiState.Loading -> CenterBox { CircularProgressIndicator() }
                is ListUiState.Error -> CenterBox {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text("Ошибка: ${s.message}")
                        Spacer(Modifier.height(8.dp))
                        Button(onClick = vm::retry) { Text("Повторить") }
                    }
                }
                is ListUiState.Success -> {
                    if (s.items.isEmpty()) {
                        CenterBox { Text("Ничего не найдено") }
                    } else {
                        LazyColumn(Modifier.fillMaxSize()) {
                            items(s.items, key = { it.id + it.awardYear }) { l ->
                                LaureateRow(l, onClick = { onOpen(l) })
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun FiltersBar(
    filter: Filter,
    onYearChange: (Int?) -> Unit,
    onCategoryChange: (String?) -> Unit,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        var yearText by remember(filter.year) { mutableStateOf(filter.year?.toString().orEmpty()) }
        OutlinedTextField(
            value = yearText,
            onValueChange = {
                yearText = it.filter(Char::isDigit).take(4)
                onYearChange(yearText.toIntOrNull())
            },
            label = { Text("Год") },
            modifier = Modifier.width(110.dp),
            singleLine = true,
        )
        Spacer(Modifier.width(12.dp))
        CategoryDropdown(
            selected = filter.category,
            onSelect = onCategoryChange,
            modifier = Modifier.weight(1f),
        )
    }
}

@Composable
private fun CategoryDropdown(
    selected: String?,
    onSelect: (String?) -> Unit,
    modifier: Modifier = Modifier,
) {
    var expanded by remember { mutableStateOf(false) }
    Box(modifier) {
        OutlinedButton(
            onClick = { expanded = true },
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(
                text = selected?.replaceFirstChar { it.uppercase() } ?: "Все категории",
                modifier = Modifier.weight(1f),
            )
            Icon(Icons.Filled.ArrowDropDown, contentDescription = null)
        }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            DropdownMenuItem(
                text = { Text("Все категории") },
                onClick = { onSelect(null); expanded = false },
            )
            NobelCategories.forEach { cat ->
                DropdownMenuItem(
                    text = { Text(cat.replaceFirstChar { it.uppercase() }) },
                    onClick = { onSelect(cat); expanded = false },
                )
            }
        }
    }
}

@Composable
private fun LaureateRow(l: Laureate, onClick: () -> Unit) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 6.dp)
            .clickable(onClick = onClick),
    ) {
        Column(Modifier.padding(12.dp)) {
            Text(
                text = l.fullName.ifBlank { "—" },
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
            )
            Spacer(Modifier.height(4.dp))
            Text(
                text = "${l.awardYear} · ${l.category.replaceFirstChar { it.uppercase() }}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.primary,
            )
            if (l.motivation.isNotBlank()) {
                Spacer(Modifier.height(6.dp))
                Text(
                    text = l.motivation.take(100) + if (l.motivation.length > 100) "…" else "",
                    style = MaterialTheme.typography.bodyMedium,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

// ----- Экран детализации -----

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LaureateDetailScreen(id: String, onBack: () -> Unit) {
    // Базовые поля (имя, год, категория, мотивация) берём из общего кэша,
    // флаг "в избранном" подгружаем в репозитории.
    val fallback = remember(id) { AppContainer.laureatesCache[id] }

    val vm: DetailViewModel = viewModel(factory = vmFactory)
    val state by vm.state.collectAsState()

    LaunchedEffect(id) {
        if (fallback != null) vm.load(id, fallback)
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Лауреат") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Назад")
                    }
                },
                actions = {
                    val s = state
                    if (s is DetailUiState.Success) {
                        IconButton(onClick = { vm.toggleFavorite(s.details) }) {
                            Icon(
                                imageVector = if (s.details.isFavorite) Icons.Filled.Favorite else Icons.Filled.FavoriteBorder,
                                contentDescription = "В избранное",
                                tint = if (s.details.isFavorite) MaterialTheme.colorScheme.primary
                                       else MaterialTheme.colorScheme.onSurface,
                            )
                        }
                    }
                }
            )
        }
    ) { padding ->
        Box(Modifier.padding(padding).fillMaxSize()) {
            when {
                fallback == null -> CenterBox { Text("Откройте лауреата из списка") }
                state is DetailUiState.Loading -> CenterBox { CircularProgressIndicator() }
                state is DetailUiState.Error -> CenterBox {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text("Ошибка: ${(state as DetailUiState.Error).message}")
                        Spacer(Modifier.height(8.dp))
                        Button(onClick = { vm.load(id, fallback) }) { Text("Повторить") }
                    }
                }
                state is DetailUiState.Success -> DetailContent((state as DetailUiState.Success).details)
            }
        }
    }
}

@Composable
private fun DetailContent(d: LaureateDetails) {
    Column(
        Modifier
            .fillMaxSize()
            .padding(16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        if (d.portraitUrl != null) {
            AsyncImage(
                model = d.portraitUrl,
                contentDescription = d.fullName,
                modifier = Modifier.size(160.dp),
            )
        } else {
            Icon(
                imageVector = Icons.Filled.Person,
                contentDescription = null,
                modifier = Modifier.size(120.dp),
                tint = MaterialTheme.colorScheme.primary,
            )
        }
        Spacer(Modifier.height(12.dp))
        Text(
            text = d.fullName,
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.Bold,
        )
        Spacer(Modifier.height(4.dp))
        Text(
            text = "${d.awardYear} · ${d.category.replaceFirstChar { it.uppercase() }}",
            color = MaterialTheme.colorScheme.primary,
        )

        if (d.motivation.isNotBlank()) {
            Spacer(Modifier.height(16.dp))
            Text("Мотивация", style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(4.dp))
            Text(d.motivation)
        }
    }
}

// ----- Экран избранного -----

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FavoritesScreen(
    onOpen: (Laureate) -> Unit,
    onBack: () -> Unit,
) {
    val vm: FavoritesViewModel = viewModel(factory = vmFactory)
    val state by vm.state.collectAsState()

    LaunchedEffect(Unit) { vm.load() }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Избранное") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Назад")
                    }
                }
            )
        }
    ) { padding ->
        Box(Modifier.padding(padding).fillMaxSize()) {
            when (val s = state) {
                ListUiState.Loading -> CenterBox { CircularProgressIndicator() }
                is ListUiState.Error -> CenterBox {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text("Ошибка: ${s.message}")
                        Spacer(Modifier.height(8.dp))
                        Button(onClick = vm::load) { Text("Повторить") }
                    }
                }
                is ListUiState.Success -> {
                    if (s.items.isEmpty()) {
                        CenterBox { Text("Список избранного пуст") }
                    } else {
                        LazyColumn(Modifier.fillMaxSize()) {
                            items(s.items, key = { it.id + it.awardYear }) { l ->
                                LaureateRow(l, onClick = { onOpen(l) })
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun CenterBox(content: @Composable () -> Unit) {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) { content() }
    }
}
