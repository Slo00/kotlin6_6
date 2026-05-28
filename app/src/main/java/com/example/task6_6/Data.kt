package com.example.task6_6

import android.content.Context
import android.util.Log
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.engine.android.Android
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.plugins.defaultRequest
import io.ktor.client.plugins.logging.LogLevel
import io.ktor.client.plugins.logging.Logger
import io.ktor.client.plugins.logging.Logging
import io.ktor.client.request.delete
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.URLProtocol
import io.ktor.http.contentType
import io.ktor.http.isSuccess
import io.ktor.serialization.kotlinx.json.json
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

// ======================================================
// Data-слой: DTO + удалённый источник (Ktor) + реализация репозитория.
// Здесь же простой DI-контейнер (AppContainer) и хранение JWT.
// ======================================================

// ----- DTO под наш сервер из Задания 5 -----

@Serializable
data class LoginRequest(val username: String, val password: String)

@Serializable
data class TokenResponse(val token: String)

@Serializable
data class PrizeDto(
    val id: Int,
    val awardYear: Int,
    val category: String,
    val fullName: String = "",
    val motivation: String? = null,
    val detailLink: String? = null,
    val laureates: List<LaureateRemoteDto> = emptyList(),
)

@Serializable
data class LaureateRemoteDto(
    val id: Int,
    val fullName: String,
    val portion: String? = null,
    val motivation: String? = null,
    val portraitUrl: String? = null,
)

// ----- Хранение JWT в DataStore -----

private val Context.authStore by preferencesDataStore("auth")

class TokenStore(private val ctx: Context) {
    private val key = stringPreferencesKey("token")

    @Volatile
    var cached: String? = null
        private set

    suspend fun load() {
        cached = ctx.authStore.data.map { it[key] }.first()
    }

    suspend fun save(t: String) {
        cached = t
        ctx.authStore.edit { it[key] = t }
    }

    suspend fun clear() {
        cached = null
        ctx.authStore.edit { it.remove(key) }
    }
}

// ----- Удалённый источник данных -----

class NobelApi(private val client: HttpClient) {

    suspend fun login(req: LoginRequest): Pair<HttpStatusCode, TokenResponse?> {
        val resp = client.post("login") {
            contentType(ContentType.Application.Json)
            setBody(req)
        }
        return if (resp.status.isSuccess()) resp.status to resp.body()
        else resp.status to null
    }

    suspend fun prizes(): List<PrizeDto> = client.get("prizes").body()
    suspend fun favorites(): List<PrizeDto> = client.get("users/me/prizes").body()
    suspend fun addFavorite(id: Int) { client.post("users/me/prizes/$id") }
    suspend fun removeFavorite(id: Int) { client.delete("users/me/prizes/$id") }
}

// ----- Реализация репозитория: DTO -> Entity -----

class NobelRepositoryImpl(
    private val api: NobelApi,
    private val tokens: TokenStore,
) : NobelRepository {

    // Локальный кэш id любимых премий — чтобы быстро узнать "в избранном или нет"
    // без лишнего запроса при каждом открытии детализации.
    private var favCache: MutableSet<Int> = mutableSetOf()
    private var favLoaded = false

    override suspend fun login(username: String, password: String): Result<Unit> = runCatching {
        val (status, body) = api.login(LoginRequest(username, password))
        if (status == HttpStatusCode.Unauthorized) error("Неверный логин или пароль")
        if (!status.isSuccess() || body == null) error("Ошибка ${status.value}")
        tokens.save(body.token)
        favLoaded = false  // обновим избранное под нового пользователя
    }

    override suspend fun logout() {
        tokens.clear()
        favCache.clear()
        favLoaded = false
    }

    override fun isLoggedIn(): Boolean = !tokens.cached.isNullOrBlank()

    override suspend fun getLaureates(filter: Filter): Result<List<Laureate>> = runCatching {
        val all = api.prizes()
        // фильтрация по году/категории делается на клиенте — сервер /prizes отдаёт всё подряд
        val filtered = all.filter { p ->
            (filter.year == null || p.awardYear == filter.year) &&
            (filter.category.isNullOrBlank() || p.category.equals(filter.category, ignoreCase = true))
        }
        // Раскладываем призы в плоский список лауреатов (один приз = несколько лауреатов).
        filtered.flatMap { prize -> prize.toLaureates() }
    }

    override suspend fun getLaureateDetails(id: String, fallback: Laureate): Result<LaureateDetails> = runCatching {
        // У нашего сервера нет отдельного эндпоинта /laureate/{id} — берём из общего кэша
        // и обогащаем флагом "в избранном".
        LaureateDetails(
            id = id,
            prizeId = fallback.prizeId,
            fullName = fallback.fullName,
            awardYear = fallback.awardYear,
            category = fallback.category,
            motivation = fallback.motivation,
            portraitUrl = null, // в v1 Nobel API портретов нет, сервер кладёт null
            isFavorite = isFavorite(fallback.prizeId),
        )
    }

    override suspend fun getFavorites(): Result<List<Laureate>> = runCatching {
        val all = api.favorites()
        favCache = all.map { it.id }.toMutableSet()
        favLoaded = true
        all.flatMap { it.toLaureates() }
    }

    override suspend fun addFavorite(prizeId: Int): Result<Unit> = runCatching {
        api.addFavorite(prizeId); favCache.add(prizeId); Unit
    }

    override suspend fun removeFavorite(prizeId: Int): Result<Unit> = runCatching {
        api.removeFavorite(prizeId); favCache.remove(prizeId); Unit
    }

    override suspend fun isFavorite(prizeId: Int): Boolean {
        if (!favLoaded) getFavorites()
        return prizeId in favCache
    }

    // Маппинг PrizeDto -> List<Laureate>: каждый лауреат внутри приза становится
    // отдельной карточкой в списке.
    private fun PrizeDto.toLaureates(): List<Laureate> = laureates.map { l ->
        Laureate(
            id = l.id.toString(),
            prizeId = id,
            fullName = l.fullName,
            motivation = l.motivation ?: motivation.orEmpty(),
            awardYear = awardYear.toString(),
            category = category,
            portion = l.portion.orEmpty(),
        )
    }
}

// ----- DI: один HttpClient на приложение -----

object AppContainer {

    private lateinit var appCtx: Context

    fun init(ctx: Context) {
        if (this::appCtx.isInitialized) return
        appCtx = ctx.applicationContext
        // Подтягиваем токен синхронно при старте, чтобы он сразу шёл в Authorization.
        runBlocking { tokens.load() }
    }

    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
    }

    val tokens: TokenStore by lazy { TokenStore(appCtx) }

    private val httpClient: HttpClient by lazy {
        HttpClient(Android) {
            install(ContentNegotiation) { json(json) }

            install(Logging) {
                logger = object : Logger {
                    override fun log(message: String) { Log.d("KtorClient", message) }
                }
                level = LogLevel.INFO
            }

            install(HttpTimeout) {
                requestTimeoutMillis = 15_000
                connectTimeoutMillis = 15_000
                socketTimeoutMillis = 15_000
            }

            // baseUrl + интерсептор-токен на все запросы
            defaultRequest {
                url {
                    protocol = URLProtocol.HTTP
                    host = "10.0.2.2"     // localhost машины-хоста с точки зрения эмулятора
                    port = 8080
                }
                tokens.cached?.let { header(HttpHeaders.Authorization, "Bearer $it") }
            }
        }
    }

    val repository: NobelRepository by lazy { NobelRepositoryImpl(NobelApi(httpClient), tokens) }
    val login by lazy { LoginUseCase(repository) }
    val getLaureates by lazy { GetLaureatesUseCase(repository) }
    val getLaureateDetails by lazy { GetLaureateDetailsUseCase(repository) }
    val getFavorites by lazy { GetFavoritesUseCase(repository) }
    val toggleFavorite by lazy { ToggleFavoriteUseCase(repository) }

    // In-memory кэш лауреатов из последней загрузки.
    // Лежит здесь, а не во ViewModel, чтобы оставаться общим между экраном списка
    // и экраном детализации (каждый NavBackStackEntry получает свою VM).
    val laureatesCache: MutableMap<String, Laureate> = mutableMapOf()
}
