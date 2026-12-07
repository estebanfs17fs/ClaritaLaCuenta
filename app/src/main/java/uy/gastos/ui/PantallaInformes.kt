@file:OptIn(ExperimentalMaterial3Api::class)

package uy.gastos.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.DateRangePicker
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.InputChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberDateRangePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import uy.gastos.data.Cambios
import uy.gastos.data.Db

/** Una fila de los gráficos del informe: un comercio o un rubro con lo que se gastó. */
private data class Fila(val nombre: String, val monto: Long, val compras: Int, val color: Color)

private const val SIN_RUBRO = "Sin rubro"
private const val MAX_COMERCIOS = 10

/** Atajos de período; el rango personalizado se elige en el calendario. */
private enum class Atajo(val nombre: String) {
    ESTE_MES("Este mes"), MES_PASADO("Mes pasado"), TRES_MESES("Últimos 3 meses"),
    ESTE_ANIO("Este año"), ANIO_PASADO("Año pasado");

    /** Rango [desde, hasta] con ambos días incluidos. */
    fun rango(hoy: LocalDate): Pair<LocalDate, LocalDate> = when (this) {
        ESTE_MES -> hoy.withDayOfMonth(1) to hoy
        MES_PASADO -> hoy.minusMonths(1).withDayOfMonth(1).let { it to it.plusMonths(1).minusDays(1) }
        TRES_MESES -> hoy.minusMonths(2).withDayOfMonth(1) to hoy
        ESTE_ANIO -> hoy.withDayOfYear(1) to hoy
        ANIO_PASADO -> hoy.minusYears(1).withDayOfYear(1).let { it to it.plusYears(1).minusDays(1) }
    }
}

/**
 * Informe de un lapso de tiempo elegido libremente: en qué comercios y en qué rubros se concentra
 * el gasto, para una, varias o todas las cuentas.
 */
@Composable
fun PantallaInformes(
    modifier: Modifier, filtro: Set<Long>, alCambiarFiltro: (Set<Long>) -> Unit, alVolver: () -> Unit,
) {
    val ctx = LocalContext.current
    val version by Cambios.version.collectAsState()
    val db = remember { Db.get(ctx) }
    val hoy = LocalDate.now()

    var desdeTexto by rememberSaveable { mutableStateOf(Atajo.ESTE_MES.rango(hoy).first.toString()) }
    var hastaTexto by rememberSaveable { mutableStateOf(hoy.toString()) }
    val desde = LocalDate.parse(desdeTexto)
    val hasta = LocalDate.parse(hastaTexto)
    var calendarioAbierto by remember { mutableStateOf(false) }
    var rubroElegido by rememberSaveable { mutableStateOf<String?>(null) }
    var verTodos by rememberSaveable { mutableStateOf(false) }

    val cuentas = remember(version) { db.cuentas() }
    val ids = cuentas.map { it.id }
    val nombres = cuentas.associate { it.id to it.nombre }
    val filtroValido = filtro.filter { it == 0L || it in ids }.toSet()
    val todos = remember(version, desdeTexto, hastaTexto) {
        db.movimientos(desde.toString(), hasta.plusDays(1).toString())
    }
    val egresos = todos.filter {
        it.tipo == "egreso" && (filtroValido.isEmpty() || claveDestino(it.cuentaEfectiva) in filtroValido)
    }

    val monedas = egresos.map { it.moneda }.distinct().sortedDescending() // UYU primero
    var monedaElegida by rememberSaveable { mutableStateOf("UYU") }
    val moneda = if (monedaElegida in monedas || monedas.isEmpty()) monedaElegida else monedas.first()
    val delaMoneda = egresos.filter { it.moneda == moneda }
    val total = delaMoneda.sumOf { it.montoCentavos }
    val dias = ChronoUnit.DAYS.between(desde, hasta) + 1

    // Rubros: colores estables por orden de monto; "Sin rubro" siempre gris.
    val porRubro = delaMoneda.groupBy { it.rubro?.takeIf { r -> r.isNotBlank() } ?: SIN_RUBRO }
        .map { (r, ms) -> r to ms }
        .sortedByDescending { (_, ms) -> ms.sumOf { it.montoCentavos } }
    var indiceColor = 0
    val filasRubro = porRubro.map { (r, ms) ->
        val color = if (r == SIN_RUBRO) Paleta.personal else Paleta.cuenta(indiceColor++)
        Fila(r, ms.sumOf { it.montoCentavos }, ms.size, color)
    }
    val rubroValido = rubroElegido?.takeIf { r -> filasRubro.any { it.nombre == r } }
    val colorRubro = filasRubro.associate { it.nombre to it.color }

    val primario = MaterialTheme.colorScheme.primary
    val gris = MaterialTheme.colorScheme.outline
    val movsComercio = if (rubroValido == null) delaMoneda
    else delaMoneda.filter { (it.rubro?.takeIf { r -> r.isNotBlank() } ?: SIN_RUBRO) == rubroValido }
    val todasComercio = movsComercio.groupBy { it.comercioId?.toString() ?: "m:${it.nombreMostrado}" }
        .map { (_, ms) ->
            val primero = ms.first()
            val rubro = primero.rubro?.takeIf { it.isNotBlank() } ?: SIN_RUBRO
            Fila(primero.nombreMostrado, ms.sumOf { it.montoCentavos }, ms.size,
                colorRubro[rubro] ?: primario)
        }
        .sortedByDescending { it.monto }
    val filasComercio = if (verTodos || todasComercio.size <= MAX_COMERCIOS + 1) todasComercio
    else todasComercio.take(MAX_COMERCIOS) + todasComercio.drop(MAX_COMERCIOS).let { resto ->
        Fila("Otros ${resto.size} comercios", resto.sumOf { it.monto }, resto.sumOf { it.compras },
            gris)
    }
    val totalComercio = movsComercio.sumOf { it.montoCentavos }
    // Concentración: qué parte del gasto se va en los 3 comercios principales.
    val top3 = if (totalComercio > 0) todasComercio.take(3).sumOf { it.monto } * 100 / totalComercio else 0

    val scroll = TopAppBarDefaults.enterAlwaysScrollBehavior()
    Scaffold(
        modifier.nestedScroll(scroll.nestedScrollConnection),
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        topBar = {
            TopAppBar(
                title = { Text("Informes") }, scrollBehavior = scroll,
                navigationIcon = {
                    IconButton(onClick = alVolver) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Volver") }
                },
            )
        },
    ) { relleno ->
        Column(
            Modifier.padding(relleno).fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            // Lapso de tiempo
            Row(
                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Atajo.entries.forEach { a ->
                    val (d, h) = a.rango(hoy)
                    FilterChip(
                        selected = d == desde && h == hasta,
                        onClick = { desdeTexto = d.toString(); hastaTexto = h.toString() },
                        label = { Text(a.nombre) },
                    )
                }
            }
            AssistChip(
                onClick = { calendarioAbierto = true },
                label = { Text("${fechaCorta(desde)} – ${fechaCorta(hasta)} · $dias ${if (dias == 1L) "día" else "días"}") },
                leadingIcon = { Icon(Icons.Filled.DateRange, null) },
            )
            FiltroCuentas(cuentas, filtroValido, alCambiarFiltro)
            if (monedas.size > 1) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    monedas.forEach { m ->
                        FilterChip(selected = m == moneda, onClick = { monedaElegida = m },
                            label = { Text(if (m == "USD") "Dólares" else "Pesos") })
                    }
                }
            }

            // Totales
            Card(
                Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(containerColor = colorHeroe(), contentColor = colorSobreHeroe()),
                shape = MaterialTheme.shapes.large,
            ) {
                Column(Modifier.padding(24.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        if (filtroValido.isEmpty()) "Gastado en total"
                        else "Gastado en " + filtroValido.map { if (it == 0L) "Personal" else nombres[it] ?: "" }
                            .filter { it.isNotEmpty() }.joinToString(" + "),
                        style = MaterialTheme.typography.labelLarge, color = colorSobreHeroe().copy(alpha = 0.85f),
                        maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                    Text(dinero(total, moneda), fontWeight = FontWeight.SemiBold,
                        style = MaterialTheme.typography.displaySmall, maxLines = 1)
                    Text(
                        "${delaMoneda.size} ${if (delaMoneda.size == 1) "compra" else "compras"} · " +
                            "${dineroCorto(total / dias, moneda)} por día",
                        style = MaterialTheme.typography.bodyMedium, color = colorSobreHeroe().copy(alpha = 0.85f),
                    )
                }
            }

            if (total == 0L) {
                ElevatedCard(Modifier.fillMaxWidth()) {
                    Text("No hay gastos en estas fechas para las cuentas elegidas. Probá con otro período o con \"Todas\".",
                        Modifier.padding(16.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            } else {
                // Gasto por rubro
                ElevatedCard(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text("Por rubro", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                        Text("Tocá un rubro para ver sus comercios.", style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                        BarraProporcion(filasRubro, rubroValido)
                        val maximo = filasRubro.maxOf { it.monto }
                        filasRubro.forEach { f ->
                            FilaBarra(f, total, maximo, moneda, apagada = rubroValido != null && rubroValido != f.nombre) {
                                rubroElegido = if (rubroValido == f.nombre) null else f.nombre
                            }
                        }
                        filasRubro.firstOrNull { it.nombre == SIN_RUBRO }?.let { sin ->
                            Text(
                                "${Math.round(sin.monto * 100.0 / total)}% del gasto es de comercios sin rubro. " +
                                    "Asignalo en la pestaña Comercios.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }

                // Gasto por comercio
                ElevatedCard(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text("Dónde se concentra el gasto", style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold)
                        if (rubroValido != null) {
                            InputChip(
                                selected = true, onClick = { rubroElegido = null },
                                label = { Text(rubroValido) },
                                leadingIcon = { Punto(colorRubro[rubroValido] ?: Color.Gray, 10.dp) },
                                trailingIcon = { Icon(Icons.Filled.Close, "Ver todos los rubros", Modifier.size(18.dp)) },
                            )
                        }
                        if (todasComercio.size >= 3) {
                            Text(
                                "Los 3 primeros comercios suman el $top3% de lo gastado" +
                                    (rubroValido?.let { " en $it" } ?: "") + ".",
                                style = MaterialTheme.typography.bodyMedium,
                            )
                        }
                        val maximo = filasComercio.maxOfOrNull { it.monto } ?: 1L
                        filasComercio.forEach { f -> FilaBarra(f, totalComercio, maximo, moneda, apagada = false, alTocar = null) }
                        if (todasComercio.size > MAX_COMERCIOS + 1) {
                            TextButton(onClick = { verTodos = !verTodos }) {
                                Text(if (verTodos) "Ver solo los $MAX_COMERCIOS principales"
                                else "Ver los ${todasComercio.size} comercios")
                            }
                        }
                    }
                }
            }
            Spacer(Modifier.height(16.dp))
        }
    }

    if (calendarioAbierto) {
        val estado = rememberDateRangePickerState(
            initialSelectedStartDateMillis = desde.aMillis(),
            initialSelectedEndDateMillis = hasta.aMillis(),
        )
        DatePickerDialog(
            onDismissRequest = { calendarioAbierto = false },
            confirmButton = {
                TextButton(
                    enabled = estado.selectedStartDateMillis != null,
                    onClick = {
                        val d = estado.selectedStartDateMillis?.aFecha()
                        if (d != null) {
                            desdeTexto = d.toString()
                            hastaTexto = (estado.selectedEndDateMillis?.aFecha() ?: d).toString()
                        }
                        calendarioAbierto = false
                    },
                ) { Text("Aplicar") }
            },
            dismissButton = { TextButton(onClick = { calendarioAbierto = false }) { Text("Cancelar") } },
        ) {
            DateRangePicker(
                estado, Modifier.weight(1f),
                title = { Text("Elegí desde y hasta", Modifier.padding(start = 24.dp, top = 16.dp)) },
            )
        }
    }
}

/** Fila con nombre, porcentaje, monto y una barra horizontal proporcional al mayor. */
@Composable
private fun FilaBarra(f: Fila, total: Long, maximo: Long, moneda: String, apagada: Boolean, alTocar: (() -> Unit)?) {
    val base = Modifier.fillMaxWidth().clip(MaterialTheme.shapes.small)
    val alfa = if (apagada) 0.4f else 1f
    Column(
        (if (alTocar != null) base.clickable(onClick = alTocar) else base).padding(vertical = 2.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Punto(f.color.copy(alpha = alfa), 10.dp)
            Text(f.nombre, Modifier.weight(1f).padding(start = 12.dp), maxLines = 1, overflow = TextOverflow.Ellipsis,
                color = MaterialTheme.colorScheme.onSurface.copy(alpha = alfa))
            Text("${Math.round(f.monto * 100.0 / total.coerceAtLeast(1))}%", Modifier.padding(end = 12.dp),
                style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(dinero(f.monto, moneda), fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface.copy(alpha = alfa))
        }
        Box(
            Modifier.fillMaxWidth().height(8.dp).clip(RoundedCornerShape(4.dp))
                .background(MaterialTheme.colorScheme.surfaceContainerHighest),
        ) {
            val fraccion = crecerDesdeCero(f.monto.toFloat() / maximo.coerceAtLeast(1))
            Box(Modifier.fillMaxWidth(fraccion.coerceIn(0.01f, 1f)).fillMaxHeight()
                .clip(RoundedCornerShape(4.dp)).background(f.color.copy(alpha = alfa)))
        }
        Text("${f.compras} ${if (f.compras == 1) "compra" else "compras"}", Modifier.padding(start = 22.dp),
            style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** Barra dividida por rubro: la proporción de cada uno de un vistazo. */
@Composable
private fun BarraProporcion(filas: List<Fila>, elegido: String?) {
    Row(
        Modifier.fillMaxWidth().height(14.dp).clip(RoundedCornerShape(7.dp)),
        horizontalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        filas.forEach { f ->
            val peso = crecerDesdeCero(f.monto.toFloat())
            val color = if (elegido != null && elegido != f.nombre) f.color.copy(alpha = 0.3f) else f.color
            Box(Modifier.weight(peso.coerceAtLeast(0.0001f)).fillMaxHeight().background(color))
        }
    }
}

private fun fechaCorta(d: LocalDate): String = d.format(DateTimeFormatter.ofPattern("d/M/yyyy"))

// El calendario de Material trabaja con milisegundos en UTC.
private fun LocalDate.aMillis(): Long = atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
private fun Long.aFecha(): LocalDate = Instant.ofEpochMilli(this).atZone(ZoneOffset.UTC).toLocalDate()
