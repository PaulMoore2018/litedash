package com.irvingguerra.litedash

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.edit
import com.irvingguerra.litedash.feature.map.HereMaps
import com.irvingguerra.litedash.feature.map.HereService
import java.util.Calendar
import java.util.TimeZone

/**
 * Cuántos pedidos a HERE lleva este equipo en el mes (imágenes del mapa, nombres y rutas) y tu tope: HERE da un cupo
 * gratis al mes por servicio y cobra lo que pase. Al llegar al tope, el mapa vuelve a ser el de LiteDash hasta el mes
 * siguiente ([capped]). Es la cuenta de este equipo, no la de HERE: no ve lo que gastaron otros equipos con la misma
 * clave ni lo de antes de instalar esta versión. El mes es el de HERE (UTC).
 */
internal object HereUsage {
    private const val FILE = "here_usage"
    private const val MONTH = "month"
    private const val SAVE_EVERY = 20

    private var prefs: SharedPreferences? = null
    private val counts = IntArray(HereService.entries.size)
    private var month = ""
    private var monthEnds = 0L
    private var unsaved = 0
    private var cap = 0

    /** Se llegó al tope de este mes: el mapa de HERE no se pide más hasta el siguiente. */
    var capped by mutableStateOf(false)
        private set

    /** Lo que se muestra en Ajustes (se pone al día cada tantos pedidos, no con cada uno). */
    var shown by mutableStateOf(IntArray(HereService.entries.size))
        private set

    /** Al arrancar: lo guardado y tu tope ([cap]; 0 = sin tope). */
    fun start(context: Context, cap: Int) = synchronized(this) {
        val p = context.applicationContext.getSharedPreferences(FILE, Context.MODE_PRIVATE)
        prefs = p
        month = p.getString(MONTH, "") ?: ""
        for (s in HereService.entries) counts[s.ordinal] = p.getInt(s.name, 0)
        this.cap = cap
        roll(System.currentTimeMillis())
        publish()
        HereMaps.meter = ::count
    }

    fun setCap(cap: Int) = synchronized(this) {
        this.cap = cap
        publish()
    }

    private fun count(service: HereService) = synchronized(this) {
        roll(System.currentTimeMillis())
        counts[service.ordinal]++
        val reached = over()
        if (++unsaved >= SAVE_EVERY || reached != capped) {
            save()
            publish()
        }
    }

    /** ¿Las imágenes o los nombres llegaron al tope? (Las rutas no cuentan: su cupo es aparte y queda muy lejos.) */
    private fun over() = cap > 0 && (counts[HereService.MAP.ordinal] >= cap || counts[HereService.NAMES.ordinal] >= cap)

    private fun publish() {
        shown = counts.copyOf()
        capped = over()
    }

    private fun save() {
        unsaved = 0
        prefs?.edit {
            putString(MONTH, month)
            for (s in HereService.entries) putInt(s.name, counts[s.ordinal])
        }
    }

    /** Mes nuevo: la cuenta empieza de cero. */
    private fun roll(now: Long) {
        if (now < monthEnds && month.isNotEmpty()) return
        val c = Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply { timeInMillis = now }
        val current = "${c.get(Calendar.YEAR)}-${c.get(Calendar.MONTH) + 1}"
        c.set(c.get(Calendar.YEAR), c.get(Calendar.MONTH), 1, 0, 0, 0)
        c.set(Calendar.MILLISECOND, 0)
        c.add(Calendar.MONTH, 1)
        monthEnds = c.timeInMillis
        if (current == month) return
        month = current
        counts.fill(0)
        save()
    }
}

/** Los topes que se ofrecen (pedidos al mes; 0 = sin tope). El cupo gratis de HERE es de 30,000 por servicio. */
internal val HERE_CAPS = listOf(0, 10_000, 20_000, 28_000)
internal const val HERE_CAP_DEFAULT = 28_000
