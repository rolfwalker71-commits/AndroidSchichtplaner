package ch.rolfwalker.shiftplanner.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.BeachAccess
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.House
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material.icons.outlined.RadioButtonUnchecked
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import ch.rolfwalker.shiftplanner.core.DayKey
import ch.rolfwalker.shiftplanner.core.DayWish
import ch.rolfwalker.shiftplanner.core.Fmt
import ch.rolfwalker.shiftplanner.core.Holidays
import ch.rolfwalker.shiftplanner.core.L
import ch.rolfwalker.shiftplanner.core.ShiftType
import ch.rolfwalker.shiftplanner.core.Store
import ch.rolfwalker.shiftplanner.core.WishStatus
import ch.rolfwalker.shiftplanner.ui.EmptyState
import ch.rolfwalker.shiftplanner.ui.ListScreen
import ch.rolfwalker.shiftplanner.ui.RowDivider
import ch.rolfwalker.shiftplanner.ui.Section
import ch.rolfwalker.shiftplanner.ui.ShiftChip
import ch.rolfwalker.shiftplanner.ui.Tok
import ch.rolfwalker.shiftplanner.ui.section

/** Wishes for days off and vacation: record wishes and see conflicts with the plan (WishesView.swift). */
@Composable
fun WishesScreen() {
    var showAdd by rememberSaveable { mutableStateOf(false) }
    val wishes = Store.data.wishes.sortedBy { it.date }
    val byDate = Store.typesByDate
    val today = DayKey.today
    val upcoming = wishes.filter { it.date >= today }
    val past = wishes.filter { it.date < today }
    val conflicts = upcoming.count { it.status(byDate[it.date]) is WishStatus.Conflict }

    ListScreen(
        L("Wunschfrei und Ferien"),
        actions = { IconButton(onClick = { showAdd = true }) { Icon(Icons.Filled.Add, L("Wunsch hinzufügen")) } },
    ) {
        if (wishes.isEmpty()) {
            item {
                EmptyState(
                    Icons.Filled.Favorite, L("Noch keine Wünsche"),
                    L("Trage Tage ein, an denen du frei oder in den Ferien sein möchtest. Die App zeigt dir, wo der Plan dagegen spricht."),
                )
            }
        }
        if (conflicts > 0) {
            section {
                Row(Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Icon(Icons.Filled.Warning, null, tint = Tok.red)
                    Text(L("Konflikte mit dem Plan: %d", conflicts), color = Tok.red)
                }
            }
        }
        if (upcoming.isNotEmpty()) section(header = L("Kommend")) { WishList(upcoming, byDate) }
        if (past.isNotEmpty()) section(header = L("Vergangen")) { WishList(past.reversed(), byDate) }
    }

    if (showAdd) AddWishSheet { showAdd = false }
}

@Composable
private fun WishList(list: List<DayWish>, byDate: Map<String, ShiftType>) {
    list.forEachIndexed { i, wish ->
        androidx.compose.runtime.key(wish.uuid) {
            WorkSwipeRow(trailing = WorkSwipeAction(Icons.Filled.Delete, L("Löschen"), Tok.red) { Store.deleteWish(wish.uuid) }) {
                WishRow(wish, byDate[wish.date])
            }
        }
        if (i < list.lastIndex) RowDivider(inset = 56.dp)
    }
}

@Composable
private fun WishRow(wish: DayWish, type: ShiftType?) {
    val day = DayKey.date(wish.date)
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Icon(
            if (wish.isVacation) Icons.Filled.BeachAccess else Icons.Filled.House, null,
            tint = if (wish.isVacation) Tok.green else Tok.orange, modifier = Modifier.width(28.dp),
        )
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(day?.let { Fmt.weekdayDate(it) } ?: wish.date, fontWeight = FontWeight.SemiBold)
            Text(if (wish.isVacation) L("Ferien") else L("Wunschfrei"), style = MaterialTheme.typography.bodyMedium, color = Tok.secondary)
            Holidays.name(wish.date)?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = Tok.red) }
            if (wish.note.isNotEmpty()) Text(wish.note, style = MaterialTheme.typography.bodySmall, color = Tok.secondary)
        }
        when (val status = wish.status(type)) {
            WishStatus.Granted -> Icon(Icons.Filled.CheckCircle, L("Erfüllt"), tint = Tok.green)
            WishStatus.Open -> Icon(Icons.Outlined.RadioButtonUnchecked, L("Offen"), tint = Tok.secondary)
            is WishStatus.Conflict -> Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                Icon(Icons.Filled.Warning, null, tint = Tok.red)
                ShiftChip(status.type, compact = true)
            }
        }
    }
}

/** New wish for one or more days (AddWishSheet). Existing wishes on these days are replaced. */
@Composable
private fun AddWishSheet(onDismiss: () -> Unit) {
    var from by remember { mutableStateOf(DayKey.todayDate) }
    var to by remember { mutableStateOf(DayKey.todayDate) }
    var vacation by remember { mutableStateOf(false) }
    var note by remember { mutableStateOf("") }
    // ShiftIntentSupport.days: from…max(from, to), at most 62 days.
    val days = DayKey.range(from, if (to.isBefore(from)) from else to, 62)

    WorkFormSheet(
        title = L("Neuer Wunsch"),
        onDismiss = onDismiss,
        onSave = {
            for (d in days) Store.upsertWish(DayWish(date = DayKey.key(d), kind = if (vacation) DayWish.VACATION else DayWish.OFF, note = note))
            onDismiss()
        },
    ) {
        Section {
            WorkSegmented(listOf(false to L("Wunschfrei"), true to L("Ferien")), vacation) { vacation = it }
            RowDivider()
            WorkDateRow(L("Von"), from) { from = it; if (to.isBefore(it)) to = it }
            RowDivider()
            WorkDateRow(L("Bis"), if (to.isBefore(from)) from else to, min = from) { to = it }
            RowDivider()
            WorkTextRow(L("Notiz (optional)"), note) { note = it }
            RowDivider()
            Text(L("%d Tag(e)", days.size), style = MaterialTheme.typography.bodySmall, color = Tok.secondary, modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp))
        }
    }
}
