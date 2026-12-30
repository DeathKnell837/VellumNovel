package com.deathknell.vellumnovel.data.local

/** The categories the app starts with. From then on they are the reader's to rename, change and delete. */
object FirstNsfwKinds {
    val all: List<NsfwKindEntity> = listOf(
        NsfwKindEntity(name = "Harem", words = "harem, reverse harem, polygamy, polyamory"),
        NsfwKindEntity(name = "Romance", words = "romance, love story, enemies to lovers"),
        NsfwKindEntity(name = "BL", words = "bl, boys love, boy's love, yaoi, danmei, m/m, gay romance"),
        NsfwKindEntity(name = "GL", words = "gl, girls love, girl's love, yuri, baihe, f/f, lesbian"),
        NsfwKindEntity(name = "Dark", words = "dark romance, netorare, ntr, non-consensual, non-con, dubcon, mind control"),
        NsfwKindEntity(name = "A few scenes", rule = NsfwKindEntity.FEW),
        NsfwKindEntity(name = "Mostly scenes", rule = NsfwKindEntity.MANY)
    ).mapIndexed { i, kind -> kind.copy(sortOrder = i) }
}
