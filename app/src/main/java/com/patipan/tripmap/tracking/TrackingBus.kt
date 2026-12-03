package com.patipan.tripmap.tracking

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

object TrackingBus {
    private val mutableState = MutableStateFlow(TrackingState())
    val state = mutableState.asStateFlow()
    fun update(value: TrackingState) { mutableState.value = value }

    /** แก้ state แบบ atomic — กัน thread ต่าง ๆ (GPS, TTS, UI) เขียนทับกัน ทำให้ กม./จุด/ช่วงหาย */
    fun modify(block: (TrackingState) -> TrackingState) { mutableState.update(block) }

    /** เพิ่มจุดทางแยกที่ผู้ใช้แตะระบุเอง หรือที่ดึงมาจาก OSM ระหว่างทริปที่กำลังบันทึก */
    fun addJunction(junction: JunctionPoint) {
        val withId = if (junction.id == 0L) junction.copy(id = System.nanoTime()) else junction
        modify { it.copy(junctions = it.junctions + withId) }
    }

    /** เพิ่มจุดทางแยก โดยข้ามจุดที่ใกล้กับจุดที่มีอยู่แล้วมาก (กันซ้ำเวลาผู้ใช้กดซิงก์ OSM หลายครั้ง) */
    fun addJunctions(newJunctions: List<JunctionPoint>) {
        if (newJunctions.isEmpty()) return
        modify { current ->
            val toAdd = newJunctions
                .filter { c -> current.junctions.none { haversineMeters(it.latitude, it.longitude, c.latitude, c.longitude) < 15.0 } }
                .map { if (it.id == 0L) it.copy(id = System.nanoTime()) else it }
            if (toAdd.isEmpty()) current else current.copy(junctions = current.junctions + toAdd)
        }
    }

    fun removeJunction(id: Long) = modify { it.copy(junctions = it.junctions.filterNot { j -> j.id == id }) }

    /** แก้คุณสมบัติจุดทางแยก — ใช้ตอนอยู่ในโหมดวาด (ยังไม่ได้หยุดทริป) */
    fun updateJunction(updated: JunctionPoint) =
        modify { it.copy(junctions = it.junctions.map { j -> if (j.id == updated.id) updated else j }) }

    // ── ช่วงของถนน (v1.5) ─────────────────────────────────────

    fun addSegment(segment: RoadSegment) {
        val withId = if (segment.id == 0L) segment.copy(id = System.nanoTime()) else segment
        modify { it.copy(roadSegments = it.roadSegments + withId) }
    }

    fun updateSegment(updated: RoadSegment) = modify { cur ->
        if (cur.roadSegments.none { it.id == updated.id }) cur
        else cur.copy(roadSegments = cur.roadSegments.map {
            if (it.id == updated.id) updated.copy(updatedAt = System.currentTimeMillis()) else it
        })
    }

    fun removeSegment(id: Long) = modify { it.copy(roadSegments = it.roadSegments.filterNot { s -> s.id == id }) }

    /** ลบช่วงที่ทับซ้อนกับ [start]–[end] ออกก่อนเพิ่มช่วงใหม่ — กันข้อมูลซ้อนกันตอน export */
    fun replaceSegmentRange(segment: RoadSegment) {
        val withId = if (segment.id == 0L) segment.copy(id = System.nanoTime()) else segment
        modify { cur ->
            val keep = cur.roadSegments.filterNot {
                it.id != segment.id &&
                        it.startChainageMeters <= segment.endChainageMeters &&
                        it.endChainageMeters >= segment.startChainageMeters
            }
            cur.copy(roadSegments = keep + withId)
        }
    }
}
