package com.example.task6_6

// ======================================================
// Domain-слой: чистые бизнес-объекты + контракты + сценарии.
// Ни о чём не знает: ни о Ktor, ни о Compose.
// ======================================================

data class Laureate(
    val id: String,            // id лауреата (с сервера приходит как Int — кастуем в строку)
    val prizeId: Int,          // id премии — нужен для добавления в избранное
    val fullName: String,
    val motivation: String,
    val awardYear: String,
    val category: String,
    val portion: String,
)

data class LaureateDetails(
    val id: String,
    val prizeId: Int,
    val fullName: String,
    val awardYear: String,
    val category: String,
    val motivation: String,
    val portraitUrl: String?,
    val isFavorite: Boolean = false,
)

data class Filter(
    val year: Int? = null,
    val category: String? = null, // physics / chemistry / literature / peace / medicine / economics
)

// Категории - захардкожены, ибо API их не отдаёт отдельным эндпоинтом.
val NobelCategories = listOf(
    "physics", "chemistry", "literature", "peace", "medicine", "economics"
)

interface NobelRepository {
    // авторизация
    suspend fun login(username: String, password: String): Result<Unit>
    suspend fun logout()
    fun isLoggedIn(): Boolean

    // основной функционал из Задания 2
    suspend fun getLaureates(filter: Filter): Result<List<Laureate>>
    suspend fun getLaureateDetails(id: String, fallback: Laureate): Result<LaureateDetails>

    // избранное (новое из Задания 5)
    suspend fun getFavorites(): Result<List<Laureate>>
    suspend fun addFavorite(prizeId: Int): Result<Unit>
    suspend fun removeFavorite(prizeId: Int): Result<Unit>
    suspend fun isFavorite(prizeId: Int): Boolean
}

class LoginUseCase(private val repo: NobelRepository) {
    suspend operator fun invoke(username: String, password: String) =
        repo.login(username, password)
}

class GetLaureatesUseCase(private val repo: NobelRepository) {
    suspend operator fun invoke(filter: Filter) = repo.getLaureates(filter)
}

class GetLaureateDetailsUseCase(private val repo: NobelRepository) {
    suspend operator fun invoke(id: String, fallback: Laureate) =
        repo.getLaureateDetails(id, fallback)
}

class GetFavoritesUseCase(private val repo: NobelRepository) {
    suspend operator fun invoke() = repo.getFavorites()
}

class ToggleFavoriteUseCase(private val repo: NobelRepository) {
    suspend operator fun invoke(prizeId: Int, currentlyFav: Boolean): Result<Unit> =
        if (currentlyFav) repo.removeFavorite(prizeId) else repo.addFavorite(prizeId)
}
