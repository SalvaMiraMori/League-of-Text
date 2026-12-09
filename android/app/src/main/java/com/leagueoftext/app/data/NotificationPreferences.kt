package com.leagueoftext.app.data

/**
 * Grups de notificacions que l'usuari pot activar o desactivar al Perfil.
 *
 * Cada grup aplega els valors del camp `type` dels missatges de dades que envia el backend
 * (`messaging.py`): `match` per als avisos del partit (inici de la sèrie, marcador i guanyador) i els
 * tipus de `GameEvent` per a la resta.
 */
enum class NotificationCategory(val types: Set<String>) {
    /** Inici i final de cada partida i del partit (marcador de la sèrie i guanyador). */
    RESULTS(setOf("match", "game_start", "game_end")),
    DRAFT(setOf("draft")),
    /** Primera sang i multikills (doble, triple, quàdruple i pentakill). */
    HIGHLIGHT_KILLS(setOf("first_blood", "multikill")),
    /** La resta de kills: és el grup que fa més soroll (pot passar de 30 per partida). */
    KILLS(setOf("kill")),
    /** Baró, valor del baró i Drac Ancestral. */
    BARON_ELDER(setOf("baron", "baron_power_play", "elder")),
    /** Dracs elementals, punt d'ànima i ànima. */
    DRAGONS(setOf("dragon", "soul_point", "soul")),
    /** Primera torre, torres i inhibidors. */
    STRUCTURES(setOf("first_tower", "tower", "inhibitor")),
    /** Larves del Buit i Herald. */
    EARLY_OBJECTIVES(setOf("voidgrubs", "herald")),
    PAUSES(setOf("pause", "unpause"));

    companion object {
        /** Grup d'un tipus de missatge, o `null` si l'app no el coneix (p. ex. un tipus nou del backend). */
        fun of(type: String?): NotificationCategory? = entries.firstOrNull { type in it.types }

        val ALL: Set<NotificationCategory> = entries.toSet()
    }
}

/**
 * Nivells predefinits. [CUSTOM] és qualsevol combinació que no coincideix amb cap dels altres:
 * l'usuari ha tocat els grups un per un.
 */
enum class NotificationLevel(val categories: Set<NotificationCategory>?) {
    /** Només l'inici i el resultat de cada partida i del partit. */
    RESULTS(setOf(NotificationCategory.RESULTS)),

    /** Resultats, draft i els moments que canvien la partida. Sense kills normals, torres ni pauses. */
    MAJOR(
        setOf(
            NotificationCategory.RESULTS,
            NotificationCategory.DRAFT,
            NotificationCategory.HIGHLIGHT_KILLS,
            NotificationCategory.BARON_ELDER,
            NotificationCategory.DRAGONS,
        ),
    ),

    /** Tots els avisos (el comportament d'abans de tenir preferències). */
    ALL(NotificationCategory.ALL),

    CUSTOM(null);

    companion object {
        val DEFAULT = ALL

        /** Nivell que correspon a una combinació de grups. */
        fun of(categories: Set<NotificationCategory>): NotificationLevel =
            entries.firstOrNull { it.categories == categories } ?: CUSTOM
    }
}

/**
 * Si s'ha de mostrar un missatge de tipus [type] amb els grups [enabled].
 *
 * Els tipus que l'app no coneix (un backend més nou) només surten amb tots els grups activats:
 * qui ha triat «Només resultats» no ha de rebre avisos nous sense haver-ho demanat.
 */
fun shouldNotify(type: String?, enabled: Set<NotificationCategory>): Boolean {
    val category = NotificationCategory.of(type) ?: return enabled.containsAll(NotificationCategory.ALL)
    return category in enabled
}
