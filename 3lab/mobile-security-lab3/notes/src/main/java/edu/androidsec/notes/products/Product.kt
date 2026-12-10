package edu.androidsec.notes.products

/** Источник определяется при создании и не редактируется через пользовательскую форму. */
enum class ProductSource { MANUAL, FILE }

data class Product(
    val id: String,
    val name: String,
    val description: String,
    val source: ProductSource,
    val sourceFile: String? = null,
)

/** Из формы принимаем только редактируемые данные, а не идентификатор и источник. */
data class ProductInput(val name: String, val description: String) {
    fun validated(): ProductInput {
        val clean = copy(name = name.trim(), description = description.trim())
        require(clean.name.length in 1..100) { "Название: от 1 до 100 символов" }
        require(clean.description.length <= 2000) { "Описание: не более 2000 символов" }
        return clean
    }
}
