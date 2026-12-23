package ch.rolfwalker.shiftplanner.services

import ch.rolfwalker.shiftplanner.core.PlanData
import ch.rolfwalker.shiftplanner.core.Shift
import ch.rolfwalker.shiftplanner.core.ShiftType
import kotlinx.serialization.Serializable

/** Versions of a picture at the last sync: on the server and the local [ShiftType.imageVersion]. */
@Serializable
data class ImageBase(val server: Long? = null, val local: Long = 0)

/** What server and device agreed on at the last sync; the difference to it are the local changes. */
@Serializable
data class SyncBase(
    val types: Map<String, WireType> = emptyMap(),
    val days: Map<String, String> = emptyMap(),
    val images: Map<String, ImageBase> = emptyMap(),
)

/** The rules of the sync, without network or storage. */
internal object PlanMerge {
    fun base(d: PlanData): SyncBase {
        val types = d.shiftTypes.associate { it.uuid.uppercase() to WireType.of(it) }
        return SyncBase(types, d.shifts.associate { it.date to it.typeUuid.uppercase() }.filterValues { it in types })
    }

    /**
     * Local changes since [base]. If the device suddenly has no shift types at all although it had some, its data file
     * was lost: nothing is reported as deleted, so the plan is loaded again instead of being wiped on the server.
     */
    fun changes(local: PlanData, base: SyncBase): PlanChanges {
        if (lost(local, base)) return PlanChanges()
        return diff(base(local), base)
    }

    fun lost(local: PlanData, base: SyncBase) = local.shiftTypes.isEmpty() && base.types.isNotEmpty()

    private fun diff(now: SyncBase, before: SyncBase) = PlanChanges(
        types = now.types.values.filter { it != before.types[it.uuid] },
        deletedTypes = (before.types.keys - now.types.keys).toList(),
        days = now.days.filter { (d, t) -> before.days[d] != t }.map { WireDay(it.key, it.value) } +
            (before.days.keys - now.days.keys).map { WireDay(it, null) },
    )

    fun imageChanged(t: ShiftType, base: SyncBase): Boolean = base.images[t.uuid.uppercase()].let { if (it == null) t.hasImage else it.local != t.imageVersion }

    /** For "add this device's entries": only what the server does not have yet. */
    fun additions(local: PlanData, server: ServerPlan): PlanChanges {
        val now = base(local)
        val known = server.types.map { it.uuid }.toSet()
        return PlanChanges(
            // Types with an existing code are sent too: the server answers with an alias to its own type.
            types = now.types.values.filter { it.uuid !in known },
            days = now.days.filterKeys { it !in server.days }.map { WireDay(it.key, it.value) },
        )
    }

    /**
     * The server plan becomes the local plan. Changes made on the device while the sync was running
     * ([snapshot] → [current]) stay on top and are sent next time. [renames]: local → server uuid.
     */
    fun merge(snapshot: PlanData, current: PlanData, server: ServerPlan, renames: Map<String, String>): PlanData {
        fun id(uuid: String) = uuid.uppercase().let { renames[it] ?: it }
        val late = diff(base(current), base(snapshot))
        val localTypes = current.shiftTypes.associateBy { id(it.uuid) }

        val types = LinkedHashMap<String, ShiftType>()
        for (w in server.types) types[w.uuid] = w.applyTo(localTypes[w.uuid] ?: ShiftType(uuid = w.uuid))
        for (w in late.types) id(w.uuid).let { u -> types[u] = w.copy(uuid = u).applyTo(localTypes.getValue(u)) }
        for (u in late.deletedTypes) types.remove(id(u))

        val days = server.days.toMutableMap()
        for (d in late.days) if (d.typeUuid == null) days.remove(d.date) else days[d.date] = id(d.typeUuid)

        val shifts = current.shifts.associateBy { it.date }
        return current.copy(
            shiftTypes = types.values.toList(),
            shifts = days.filterValues { it in types }.toSortedMap().map { (date, type) ->
                shifts[date]?.let { if (it.typeUuid == type) it else it.copy(typeUuid = type) } ?: Shift(date = date, typeUuid = type)
            },
        )
    }
}
