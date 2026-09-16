package de.ble1st.betrachter.data

data class RecentFile(
    val uri: String,
    val displayName: String,
    val lastOpenedMillis: Long,
)
