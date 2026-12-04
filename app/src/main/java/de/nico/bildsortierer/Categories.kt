package de.nico.bildsortierer

/** Ordnet die (englischen) ML-Kit-Labels deutschen Themenordnern zu. Hier kannst du frei anpassen. */
object Categories {
    private val rules: List<Pair<String, List<String>>> = listOf(
        "Tiere/Hunde" to listOf("dog"),
        "Tiere/Katzen" to listOf("cat"),
        "Tiere/Pferde" to listOf("horse"),
        "Tiere/Vögel" to listOf("bird", "duck", "chicken", "penguin", "parrot"),
        "Tiere/Sonstige" to listOf("pet", "animal", "fish", "insect", "butterfly", "bear", "cattle", "sheep", "rabbit", "reptile", "turtle", "crab", "larva"),
        "Essen und Trinken" to listOf(
            "food", "dish", "cuisine", "pizza", "cake", "dessert", "bread", "fruit", "vegetable", "cookie", "sushi",
            "bento", "hot dog", "hamburger", "sandwich", "pasta", "noodle", "meal", "drink", "coffee", "wine", "beer",
            "cocktail", "juice", "icing", "cheese", "egg", "meat", "salad", "soup", "pie", "candy", "chocolate", "tableware", "cup"
        ),
        "Feiern und Events" to listOf("party", "christmas", "birthday", "balloon", "fireworks", "concert", "stage", "event", "wedding", "bonfire", "carnival", "halloween", "festival"),
        "Sport" to listOf("sports", "football", "soccer", "basketball", "bowling", "gym", "stadium", "racket", "skateboard", "skiing", "surfboard", "swimming", "team"),
        "Natur/Strand und Meer" to listOf("beach", "sea", "ocean", "wave", "sand", "surfing", "coast", "island", "shore"),
        "Natur/Berge" to listOf("mountain", "cliff", "hill", "canyon", "volcano", "glacier", "rock"),
        "Natur/Schnee und Winter" to listOf("snow", "ski", "iceberg", "ice", "winter"),
        "Natur/Wasser und Seen" to listOf("lake", "river", "waterfall", "pond", "marina", "dam", "pier"),
        "Natur/Blumen und Pflanzen" to listOf("flower", "plant", "garden", "petal", "rose", "tulip", "sunflower", "houseplant", "moss"),
        "Natur/Wald und Landschaft" to listOf("forest", "jungle", "field", "prairie", "desert", "farm", "park", "tree", "grass", "leaf"),
        "Natur/Himmel und Sonnenuntergang" to listOf("sunset", "dusk", "moon", "star", "rainbow", "lightning", "sky", "cloud"),
        "Fahrzeuge" to listOf("car", "vehicle", "motorcycle", "bicycle", "bus", "train", "airplane", "aircraft", "boat", "ship", "truck", "helicopter", "wheel", "tire"),
        "Stadt und Gebäude" to listOf("skyscraper", "bridge", "church", "tower", "city", "monument", "castle", "house", "temple", "road", "street", "architecture", "statue", "mosque", "building"),
        "Dokumente und Text" to listOf("paper", "poster", "newspaper", "menu", "comics", "receipt", "handwriting", "document", "book", "calendar", "whiteboard", "text"),
        "Technik" to listOf("computer", "laptop", "monitor", "mobile phone", "television", "keyboard", "screen", "gadget", "camera", "electronics", "circuit"),
        "Wohnen und Innenraum" to listOf("bedroom", "kitchen", "couch", "furniture", "interior", "bed", "bathroom", "curtain", "shelf", "lamp", "desk", "room"),
        "Kleidung und Mode" to listOf("jacket", "shoe", "jeans", "sunglasses", "dress", "hat", "fashion", "clothing", "scarf", "handbag", "jewelry", "necklace"),
        "Spielzeug und Spiele" to listOf("toy", "plush", "doll", "lego", "game", "puzzle"),
        "Kunst" to listOf("painting", "art", "sculpture", "tattoo", "drawing", "graffiti", "pattern"),
    )

    /** Sehr allgemeine Labels zählen erst, wenn nichts Konkreteres passt. */
    private val generic = setOf("sky", "cloud", "tree", "grass", "leaf", "building", "room", "pattern", "text", "art", "wheel", "tire", "rock", "field", "cup", "tableware", "team")

    private fun matches(label: String, kw: String): Boolean {
        val l = label.lowercase()
        return l == kw || (" " in kw && kw in l) || l.split(' ', '-').contains(kw)
    }

    private fun find(label: String, allowGeneric: Boolean): String? {
        for ((cat, kws) in rules) for (kw in kws) {
            if (!allowGeneric && kw in generic) continue
            if (matches(label, kw)) return cat
        }
        return null
    }

    /** labels: "Dog:0.93;Pet:0.81" (nach Sicherheit sortiert) */
    fun categorize(labels: String): String? {
        if (labels.isBlank()) return null
        val names = labels.split(';').mapNotNull { it.substringBefore(':').takeIf { s -> s.isNotBlank() } }
        for (l in names) find(l, false)?.let { return it }
        for (l in names) find(l, true)?.let { return it }
        return null
    }
}
