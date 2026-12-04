package com.obra.certificaciones.material.service;

import com.obra.certificaciones.deposito.entity.MovimientoDeposito;
import com.obra.certificaciones.deposito.entity.TipoMovimientoDeposito;
import com.obra.certificaciones.deposito.repository.MovimientoDepositoRepository;
import com.obra.certificaciones.material.entity.ItemRecepcionMaterial;
import com.obra.certificaciones.material.entity.RecepcionMaterial;
import com.obra.certificaciones.material.repository.RecepcionMaterialRepository;
import com.obra.certificaciones.oc.entity.ItemOrdenCompra;
import com.obra.certificaciones.oc.entity.OrdenCompra;
import com.obra.certificaciones.obra.entity.Obra;
import com.obra.certificaciones.proveedor.entity.Proveedor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

@Service
public class AnalisisMaterialesService {
    private static final DateTimeFormatter MES_FORMAT = DateTimeFormatter.ofPattern("MMM yyyy", Locale.forLanguageTag("es-AR"));

    private final MovimientoDepositoRepository movimientoRepository;
    private final RecepcionMaterialRepository recepcionRepository;

    public AnalisisMaterialesService(MovimientoDepositoRepository movimientoRepository,
                                     RecepcionMaterialRepository recepcionRepository) {
        this.movimientoRepository = movimientoRepository;
        this.recepcionRepository = recepcionRepository;
    }

    @Transactional(readOnly = true)
    public Map<String, Object> analizar(Obra obra, LocalDate desde, LocalDate hasta, Long proveedorId, String busqueda) {
        String termino = busqueda == null ? "" : busqueda.trim().toLowerCase(Locale.ROOT);
        List<RecepcionMaterial> todasLasRecepciones = recepcionRepository.findByObraIdWithDetalle(obra.getId());
        Map<Long, Long> proveedorPorOc = new HashMap<>();
        Map<Long, String> nombreProveedorPorOc = new HashMap<>();
        Map<Long, String> nombrePorIdProveedor = new HashMap<>();
        Map<String, Map<String, Object>> proveedores = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
        for (RecepcionMaterial recepcion : todasLasRecepciones) {
            OrdenCompra oc = recepcion.getOrdenCompra();
            if (oc == null) continue;
            Proveedor proveedor = oc.getProveedorEntidad();
            if (proveedor != null) {
                proveedorPorOc.put(oc.getId(), proveedor.getId());
                nombreProveedorPorOc.put(oc.getId(), proveedor.getNombre());
                nombrePorIdProveedor.put(proveedor.getId(), proveedor.getNombre());
                proveedores.put(proveedor.getNombre(), Map.of("id", proveedor.getId(), "nombre", proveedor.getNombre()));
            } else {
                nombreProveedorPorOc.put(oc.getId(), "Proveedor sin asignar");
            }
        }

        List<Map<String, Object>> filasRecepcion = new ArrayList<>();
        Map<String, Map<String, Object>> totalesProveedor = new LinkedHashMap<>();
        BigDecimal importeRecibido = BigDecimal.ZERO;
        int cantidadLineasRecibidas = 0;
        for (RecepcionMaterial recepcion : todasLasRecepciones) {
            if (!enRango(recepcion.getFecha(), desde, hasta)) continue;
            OrdenCompra oc = recepcion.getOrdenCompra();
            if (oc == null || (proveedorId != null && !proveedorId.equals(proveedorPorOc.get(oc.getId())))) continue;
            Proveedor proveedor = oc.getProveedorEntidad();
            String nombreProveedor = proveedor == null ? "Proveedor sin asignar" : proveedor.getNombre();
            for (ItemRecepcionMaterial itemRecepcion : recepcion.getItems()) {
                ItemOrdenCompra itemOc = itemRecepcion.getItemOrdenCompra();
                String material = nombreMaterial(itemOc);
                if (itemOc == null || !coincide(material, termino)) continue;
                BigDecimal cantidad = seguro(itemRecepcion.getCantidadRecibida());
                BigDecimal importe = cantidad.multiply(seguro(itemOc.getPrecioUnitario())).setScale(2, RoundingMode.HALF_UP);
                importeRecibido = importeRecibido.add(importe);
                cantidadLineasRecibidas++;
                Map<String, Object> agregado = totalesProveedor.computeIfAbsent(nombreProveedor, k -> {
                    Map<String, Object> value = base("proveedor", k);
                    value.put("ordenes", new java.util.HashSet<Long>());
                    value.put("recepciones", new java.util.HashSet<Long>());
                    value.put("lineas", 0);
                    value.put("importe", BigDecimal.ZERO);
                    return value;
                });
                ((Set<Long>) agregado.get("ordenes")).add(oc.getId());
                ((Set<Long>) agregado.get("recepciones")).add(recepcion.getId());
                agregado.put("lineas", (Integer) agregado.get("lineas") + 1);
                agregado.put("importe", ((BigDecimal) agregado.get("importe")).add(importe));
                filasRecepcion.add(Map.of(
                        "fecha", recepcion.getFecha(), "oc", oc.getNumero() == null ? "—" : oc.getNumero(),
                        "proveedor", nombreProveedor, "material", material,
                        "unidad", itemOc.getUnidad() == null ? "—" : itemOc.getUnidad(),
                        "cantidad", cantidad, "importe", importe, "remito", recepcion.getRemito() == null ? "—" : recepcion.getRemito()));
            }
        }

        List<Map<String, Object>> contratistas = totalesProveedor.values().stream().map(value -> {
            Map<String, Object> row = new LinkedHashMap<>(value);
            row.put("ordenes", ((Set<?>) value.get("ordenes")).size());
            row.put("recepciones", ((Set<?>) value.get("recepciones")).size());
            return row;
        }).sorted(Comparator.comparing(row -> String.valueOf(row.get("proveedor")), String.CASE_INSENSITIVE_ORDER)).toList();

        List<MovimientoDeposito> todosMovimientos = movimientoRepository.findByObraIdWithItem(obra.getId());
        String proveedorElegido = proveedorId == null ? null : nombrePorIdProveedor.get(proveedorId);
        List<MovimientoDeposito> movimientos = todosMovimientos.stream()
                .filter(m -> enRango(m.getFecha(), desde, hasta))
                .filter(m -> m.getItem() != null && coincide(m.getItem().getNombre(), termino))
                .filter(m -> proveedorId == null
                        || proveedorId.equals(proveedorPorOc.get(m.getOrdenCompraId()))
                        || (proveedorElegido != null && proveedorElegido.equalsIgnoreCase(etiqueta(m.getContratista()))))
                .toList();

        int salidasConsumo = 0;
        int prestamosPendientes = 0;
        Map<String, Map<String, Object>> usoPorMaterial = new LinkedHashMap<>();
        Map<String, Map<String, Object>> usoPorUnidad = new LinkedHashMap<>();
        Map<String, Map<String, Object>> usoPorContratista = new LinkedHashMap<>();
        Map<String, Map<String, Object>> usoPorMes = new TreeMap<>();
        Map<String, Map<String, Object>> usoPorDestino = new LinkedHashMap<>();
        Map<String, Map<String, Object>> usoPorPersona = new LinkedHashMap<>();
        List<Map<String, Object>> filasMovimientos = new ArrayList<>();

        for (MovimientoDeposito movimiento : movimientos) {
            String nombre = movimiento.getItem() == null ? "Insumo sin nombre" : movimiento.getItem().getNombre();
            String unidad = movimiento.getItem() == null || !StringUtils.hasText(movimiento.getItem().getUnidad()) ? "—" : movimiento.getItem().getUnidad();
            String tipo = movimiento.getTipo() == null ? "—" : movimiento.getTipo().getDescripcion();
            String proveedor = movimiento.getOrdenCompraId() == null ? "Sin OC de origen" : nombreProveedorPorOc.getOrDefault(movimiento.getOrdenCompraId(), "Proveedor sin asignar");
            if (movimiento.getTipo() == TipoMovimientoDeposito.SALIDA) {
                if (movimiento.isRequiereDevolucion()) {
                    if (!movimiento.isDevuelto()) {
                        prestamosPendientes++;
                    }
                } else {
                    BigDecimal cantidad = seguro(movimiento.getCantidad());
                    salidasConsumo++;
                    String claveMaterial = nombre + "|" + unidad + "|" + movimiento.getItem().getId();
                    acumularUso(usoPorMaterial, claveMaterial, nombre, unidad, cantidad);
                    usoPorMaterial.get(claveMaterial).put("stock", seguro(movimiento.getItem().getStockActual()));
                    acumularUso(usoPorUnidad, unidad, unidad, unidad, cantidad);
                    if (movimiento.getFecha() != null) {
                        String claveMes = YearMonth.from(movimiento.getFecha()).toString() + "|" + unidad;
                        String etiquetaMes = MES_FORMAT.format(movimiento.getFecha()).replace(".", "");
                        acumularUso(usoPorMes, claveMes, etiquetaMes, unidad, cantidad);
                        usoPorMes.get(claveMes).put("mes", etiquetaMes);
                    }
                    String destino = etiqueta(movimiento.getDestino());
                    String persona = etiqueta(movimiento.getTrabajadorNombre());
                    acumularUso(usoPorDestino, destino + "|" + unidad, destino, unidad, cantidad);
                    acumularUso(usoPorPersona, persona + "|" + unidad, persona, unidad, cantidad);
                    String contratista = etiqueta(movimiento.getContratista());
                    acumularUso(usoPorContratista, contratista + "|" + unidad, contratista, unidad, cantidad);
                }
            }
            Map<String, Object> fila = new LinkedHashMap<>();
            fila.put("fecha", movimiento.getFecha()); fila.put("tipo", tipo); fila.put("material", nombre);
            fila.put("cantidad", seguro(movimiento.getCantidad())); fila.put("unidad", unidad);
            fila.put("proveedor", proveedor); fila.put("oc", movimiento.getOrdenCompraNumero() == null ? "—" : movimiento.getOrdenCompraNumero());
            fila.put("persona", etiqueta(movimiento.getTrabajadorNombre())); fila.put("destino", etiqueta(movimiento.getDestino()));
            fila.put("contratista", etiqueta(movimiento.getContratista()));
            fila.put("observacion", movimiento.getObservacion() == null ? "" : movimiento.getObservacion());
            fila.put("devolucion", movimiento.isRequiereDevolucion() ? (movimiento.isDevuelto() ? "Devuelto" : "Pendiente") : "—");
            filasMovimientos.add(fila);
        }

        List<Map<String, Object>> materialesMasUsados = usoPorMaterial.values().stream()
                .sorted((a, b) -> ((BigDecimal) b.get("cantidad")).compareTo((BigDecimal) a.get("cantidad")))
                .limit(20).toList();
        Map<String, BigDecimal> maximoPorUnidad = new HashMap<>();
        usoPorMes.values().forEach(row -> maximoPorUnidad.merge((String) row.get("unidad"), (BigDecimal) row.get("cantidad"), BigDecimal::max));
        List<Map<String, Object>> mensual = usoPorMes.values().stream()
                .sorted(Comparator.comparing(row -> String.valueOf(row.get("mesClave"))))
                .toList();
        for (Map<String, Object> row : mensual) {
            BigDecimal maximo = maximoPorUnidad.getOrDefault((String) row.get("unidad"), BigDecimal.ZERO);
            row.put("porcentaje", maximo.signum() == 0 ? 0 : ((BigDecimal) row.get("cantidad")).multiply(BigDecimal.valueOf(100)).divide(maximo, 0, RoundingMode.HALF_UP).intValue());
        }
        filasMovimientos.sort(Comparator.comparing(row -> (LocalDate) row.get("fecha"), Comparator.nullsLast(Comparator.reverseOrder())));
        List<Map<String, Object>> destinos = ordenarUso(usoPorDestino);
        List<Map<String, Object>> personas = ordenarUso(usoPorPersona);
        filasMovimientos = filasMovimientos.stream().limit(150).toList();

        Map<String, Object> resultado = new LinkedHashMap<>();
        resultado.put("obra", obra.getNombre()); resultado.put("desde", desde); resultado.put("hasta", hasta);
        resultado.put("proveedores", new ArrayList<>(proveedores.values())); resultado.put("proveedorSeleccionado", proveedorId);
        resultado.put("busqueda", busqueda == null ? "" : busqueda);
        resultado.put("importeRecibido", importeRecibido); resultado.put("lineasRecibidas", cantidadLineasRecibidas);
        resultado.put("salidasConsumo", salidasConsumo);
        resultado.put("materialesConsumidos", usoPorMaterial.size());
        resultado.put("prestamosPendientes", prestamosPendientes);
        resultado.put("materialesMasUsados", materialesMasUsados); resultado.put("mensual", mensual);
        resultado.put("consumoPorUnidad", ordenarUso(usoPorUnidad));
        resultado.put("consumoPorContratista", ordenarUso(usoPorContratista));
        resultado.put("contratistas", contratistas); resultado.put("destinos", destinos); resultado.put("personas", personas);
        resultado.put("movimientos", filasMovimientos); resultado.put("totalMovimientos", movimientos.size());
        resultado.put("recepcionesDetalle", filasRecepcion.stream()
                .sorted(Comparator.comparing(row -> (LocalDate) row.get("fecha"), Comparator.nullsLast(Comparator.reverseOrder())))
                .limit(150).toList());
        return resultado;
    }

    private List<Map<String, Object>> ordenarUso(Map<String, Map<String, Object>> source) {
        return source.values().stream()
                .sorted((a, b) -> ((BigDecimal) b.get("cantidad")).compareTo((BigDecimal) a.get("cantidad")))
                .limit(15).toList();
    }

    private void acumularUso(Map<String, Map<String, Object>> target, String key, String nombre, String unidad, BigDecimal cantidad) {
        Map<String, Object> row = target.computeIfAbsent(key, k -> {
            Map<String, Object> value = base("nombre", nombre);
            value.put("unidad", unidad); value.put("cantidad", BigDecimal.ZERO); value.put("movimientos", 0);
            return value;
        });
        row.put("cantidad", ((BigDecimal) row.get("cantidad")).add(cantidad));
        row.put("movimientos", (Integer) row.get("movimientos") + 1);
        if (key.contains("|")) row.put("mesClave", key.substring(0, key.indexOf('|')));
    }

    private Map<String, Object> base(String key, Object value) {
        Map<String, Object> map = new LinkedHashMap<>(); map.put(key, value); return map;
    }

    private String nombreMaterial(ItemOrdenCompra item) {
        if (item == null) return "Material sin detalle";
        if (item.getMaterialCatalogo() != null && StringUtils.hasText(item.getMaterialCatalogo().getNombre())) return item.getMaterialCatalogo().getNombre();
        return StringUtils.hasText(item.getDetalle()) ? item.getDetalle() : "Material sin detalle";
    }

    private boolean coincide(String valor, String termino) {
        return termino.isBlank() || (valor != null && valor.toLowerCase(Locale.ROOT).contains(termino));
    }

    private boolean enRango(LocalDate fecha, LocalDate desde, LocalDate hasta) {
        return fecha != null && !fecha.isBefore(desde) && !fecha.isAfter(hasta);
    }

    private String etiqueta(String valor) { return StringUtils.hasText(valor) ? valor.trim() : "Sin asignar"; }
    private BigDecimal seguro(BigDecimal valor) { return valor == null ? BigDecimal.ZERO : valor; }
}
