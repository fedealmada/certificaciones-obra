package com.obra.certificaciones.oc.service;

import com.obra.certificaciones.certificacion.dto.UltimoCertificadoOrden;
import com.obra.certificaciones.certificacion.service.CertificacionCalculoService;
import com.obra.certificaciones.certificacion.service.CertificacionService;
import com.obra.certificaciones.material.dto.ItemMaterialResumen;
import com.obra.certificaciones.material.service.MaterialService;
import com.obra.certificaciones.oc.entity.ItemOrdenCompra;
import com.obra.certificaciones.oc.entity.OrdenCompra;
import com.obra.certificaciones.oc.repository.OrdenCompraRepository;
import com.obra.certificaciones.oc.util.ItemOrdenCompraComparators;
import com.obra.certificaciones.obra.entity.Obra;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

@Service
@RequiredArgsConstructor
public class OrdenCompraExcelExportService {
    private static final String CONTENT_TYPES = "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?><Types xmlns=\"http://schemas.openxmlformats.org/package/2006/content-types\"><Default Extension=\"rels\" ContentType=\"application/vnd.openxmlformats-package.relationships+xml\"/><Default Extension=\"xml\" ContentType=\"application/xml\"/><Override PartName=\"/xl/workbook.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.spreadsheetml.sheet.main+xml\"/><Override PartName=\"/xl/styles.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.spreadsheetml.styles+xml\"/><Override PartName=\"/xl/worksheets/sheet1.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.spreadsheetml.worksheet+xml\"/><Override PartName=\"/xl/worksheets/sheet2.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.spreadsheetml.worksheet+xml\"/></Types>";
    private static final String STYLES = "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?><styleSheet xmlns=\"http://schemas.openxmlformats.org/spreadsheetml/2006/main\"><numFmts count=\"3\"><numFmt numFmtId=\"164\" formatCode=\"#,##0.00\"/><numFmt numFmtId=\"165\" formatCode=\"0.00%\"/><numFmt numFmtId=\"166\" formatCode=\"dd/mm/yyyy\"/></numFmts><fonts count=\"2\"><font><sz val=\"10\"/><name val=\"Calibri\"/></font><font><b/><color rgb=\"FFFFFFFF\"/><sz val=\"10\"/><name val=\"Calibri\"/></font></fonts><fills count=\"3\"><fill><patternFill patternType=\"none\"/></fill><fill><patternFill patternType=\"gray125\"/></fill><fill><patternFill patternType=\"solid\"><fgColor rgb=\"FF334155\"/><bgColor indexed=\"64\"/></patternFill></fill></fills><borders count=\"1\"><border><left/><right/><top/><bottom/><diagonal/></border></borders><cellStyleXfs count=\"1\"><xf numFmtId=\"0\" fontId=\"0\" fillId=\"0\" borderId=\"0\"/></cellStyleXfs><cellXfs count=\"5\"><xf numFmtId=\"0\" fontId=\"0\" fillId=\"0\" borderId=\"0\" xfId=\"0\"/><xf numFmtId=\"0\" fontId=\"1\" fillId=\"2\" borderId=\"0\" xfId=\"0\" applyFont=\"1\" applyFill=\"1\"/><xf numFmtId=\"164\" fontId=\"0\" fillId=\"0\" borderId=\"0\" xfId=\"0\" applyNumberFormat=\"1\"/><xf numFmtId=\"165\" fontId=\"0\" fillId=\"0\" borderId=\"0\" xfId=\"0\" applyNumberFormat=\"1\"/><xf numFmtId=\"166\" fontId=\"0\" fillId=\"0\" borderId=\"0\" xfId=\"0\" applyNumberFormat=\"1\"/></cellXfs></styleSheet>";
    private final OrdenCompraRepository ordenCompraRepository;
    private final CertificacionService certificacionService;
    private final CertificacionCalculoService calculoService;
    private final MaterialService materialService;

    @Transactional(readOnly = true)
    public byte[] exportar(Obra obra) {
        List<OrdenCompra> ordenes = ordenCompraRepository.findAllForExportByObraId(obra.getId());
        List<Long> ids = ordenes.stream().map(OrdenCompra::getId).toList();
        Map<Long, UltimoCertificadoOrden> ultimos = certificacionService.ultimosPorOrdenes(ids);
        Map<Long, Map<Long, BigDecimal>> porcentajes = calculoService.porcentajesAcumuladosPorOrdenes(ids);
        Map<Long, Map<Long, BigDecimal>> montos = calculoService.montosAcumuladosPorOrdenes(ids);
        Map<Long, List<ItemMaterialResumen>> materiales = materialService.calcularResumenOrdenes(ordenes);
        Map<Long, Map<Long, ItemMaterialResumen>> materialPorItem = new HashMap<>();
        materiales.forEach((ordenId, filas) -> {
            Map<Long, ItemMaterialResumen> porItem = new HashMap<>();
            filas.forEach(fila -> porItem.put(fila.itemOrdenCompra().getId(), fila));
            materialPorItem.put(ordenId, porItem);
        });

        List<List<Object>> resumen = new ArrayList<>();
        resumen.add(List.of("N° OC", "Fecha de emisión", "Fecha de vigencia", "Proveedor", "CUIT", "Seguimiento", "Cantidad de ítems", "Total de la OC", "Total certificable", "Certificado acumulado", "Saldo certificable", "Material recibido ($)", "Material pendiente ($)", "Avance de seguimiento (%)", "Último certificado N°", "Fecha último certificado", "Observaciones"));
        List<List<Object>> detalle = new ArrayList<>();
        detalle.add(List.of("N° OC", "Fecha de emisión", "Proveedor", "Seguimiento", "Ítem", "Detalle", "Unidad", "Categoría", "Rubro", "Cantidad contratada", "Precio unitario", "Importe contratado", "Avance acumulado (%)", "Monto aplicado (certificado/recibido)", "Saldo pendiente", "Cantidad recibida", "Cantidad pendiente", "Último certificado N°", "Fecha último certificado"));

        for (OrdenCompra oc : ordenes) {
            Map<Long, BigDecimal> avances = porcentajes.getOrDefault(oc.getId(), Map.of());
            Map<Long, BigDecimal> montosOc = montos.getOrDefault(oc.getId(), Map.of());
            Map<Long, ItemMaterialResumen> materialesOc = materialPorItem.getOrDefault(oc.getId(), Map.of());
            BigDecimal totalCertificable = BigDecimal.ZERO;
            BigDecimal certificado = BigDecimal.ZERO;
            BigDecimal recibido = BigDecimal.ZERO;
            BigDecimal pendienteMaterial = BigDecimal.ZERO;
            for (ItemOrdenCompra item : oc.getItems()) {
                if (calculoService.esItemCertificable(item)) {
                    totalCertificable = totalCertificable.add(cero(item.getImporte()));
                    certificado = certificado.add(montoItem(oc, item, avances, montosOc));
                }
                ItemMaterialResumen mat = materialesOc.get(item.getId());
                if (mat != null) {
                    recibido = recibido.add(mat.montoRecibido());
                    pendienteMaterial = pendienteMaterial.add(mat.montoPendiente());
                }
            }
            BigDecimal saldoCert = totalCertificable.subtract(certificado).max(BigDecimal.ZERO);
            BigDecimal porcentaje = oc.usaSeguimientoCertificacion()
                    ? porcentaje(certificado, totalCertificable)
                    : oc.usaSeguimientoEntregas() ? porcentaje(recibido, recibido.add(pendienteMaterial)) : null;
            UltimoCertificadoOrden ultimo = ultimos.get(oc.getId());
            resumen.add(java.util.Arrays.asList(valor(oc.getNumero()), oc.getFecha(), oc.getFechaVigencia(), nombreProveedor(oc), cuitProveedor(oc), oc.getModoSeguimientoEfectivo().getDescripcion(), oc.getItems().size(), cero(oc.getTotal()), totalCertificable, certificado, saldoCert, recibido, pendienteMaterial, porcentaje, ultimo == null ? null : ultimo.getNumero(), ultimo == null ? null : ultimo.getFecha(), valor(oc.getObservacion())));

            for (ItemOrdenCompra item : oc.getItems().stream().sorted(ItemOrdenCompraComparators.POR_CODIGO_NATURAL).toList()) {
                BigDecimal avance = avances.getOrDefault(item.getId(), BigDecimal.ZERO);
                BigDecimal montoCertificado = calculoService.esItemCertificable(item) ? montoItem(oc, item, avances, montosOc) : BigDecimal.ZERO;
                BigDecimal saldoItem = calculoService.esItemCertificable(item) ? cero(item.getImporte()).subtract(montoCertificado).max(BigDecimal.ZERO) : BigDecimal.ZERO;
                ItemMaterialResumen mat = materialesOc.get(item.getId());
                BigDecimal recibidoCantidad = mat == null ? null : mat.cantidadRecibida();
                BigDecimal pendienteCantidad = mat == null ? null : mat.cantidadPendiente();
                BigDecimal montoSeguimiento = mat == null ? montoCertificado : mat.montoRecibido();
                BigDecimal saldoSeguimiento = mat == null ? saldoItem : mat.montoPendiente();
                String categoria = item.getCategoriaEntidad() != null && item.getCategoriaEntidad().getNombre() != null
                        ? item.getCategoriaEntidad().getNombre()
                        : item.getCategoria() == null ? "" : item.getCategoria().name();
                BigDecimal avanceFila = calculoService.esItemCertificable(item)
                        ? avance.divide(BigDecimal.valueOf(100))
                        : mat == null ? null : mat.porcentajeRecibido().divide(BigDecimal.valueOf(100));
                detalle.add(java.util.Arrays.asList(valor(oc.getNumero()), oc.getFecha(), nombreProveedor(oc), oc.getModoSeguimientoEfectivo().getDescripcion(), valor(item.getItem()), valor(item.getDetalle()), valor(item.getUnidad()), categoria, item.getRubroEntidad() == null ? valor(item.getRubro()) : valor(item.getRubroEntidad().getNombreCompleto()), cero(item.getCantidad()), cero(item.getPrecioUnitario()), cero(item.getImporte()), avanceFila, montoSeguimiento, saldoSeguimiento, recibidoCantidad, pendienteCantidad, ultimo == null ? null : ultimo.getNumero(), ultimo == null ? null : ultimo.getFecha()));
            }
        }
        try {
            ByteArrayOutputStream bytes = new ByteArrayOutputStream();
            try (ZipOutputStream zip = new ZipOutputStream(bytes, java.nio.charset.StandardCharsets.UTF_8)) {
                entrada(zip, "[Content_Types].xml", CONTENT_TYPES);
                entrada(zip, "_rels/.rels", "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?><Relationships xmlns=\"http://schemas.openxmlformats.org/package/2006/relationships\"><Relationship Id=\"rId1\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument\" Target=\"xl/workbook.xml\"/></Relationships>");
                entrada(zip, "xl/workbook.xml", "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?><workbook xmlns=\"http://schemas.openxmlformats.org/spreadsheetml/2006/main\" xmlns:r=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships\"><sheets><sheet name=\"Ordenes\" sheetId=\"1\" r:id=\"rId1\"/><sheet name=\"Detalle items\" sheetId=\"2\" r:id=\"rId2\"/></sheets></workbook>");
                entrada(zip, "xl/_rels/workbook.xml.rels", "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?><Relationships xmlns=\"http://schemas.openxmlformats.org/package/2006/relationships\"><Relationship Id=\"rId1\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/worksheet\" Target=\"worksheets/sheet1.xml\"/><Relationship Id=\"rId2\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/worksheet\" Target=\"worksheets/sheet2.xml\"/><Relationship Id=\"rId3\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/styles\" Target=\"styles.xml\"/></Relationships>");
                entrada(zip, "xl/styles.xml", STYLES);
                entrada(zip, "xl/worksheets/sheet1.xml", hoja(resumen, 17, new int[]{7, 8, 9, 10, 11, 12}, new int[]{13}, new int[]{1, 2, 15}));
                entrada(zip, "xl/worksheets/sheet2.xml", hoja(detalle, 19, new int[]{9, 10, 11, 13, 14, 15, 16}, new int[]{12}, new int[]{1, 18}));
            }
            return bytes.toByteArray();
        } catch (IOException e) {
            throw new IllegalStateException("No se pudo generar el archivo Excel de órdenes.", e);
        }
    }

    private BigDecimal montoItem(OrdenCompra oc, ItemOrdenCompra item, Map<Long, BigDecimal> avances, Map<Long, BigDecimal> montos) {
        BigDecimal guardado = montos.get(item.getId());
        if (guardado != null) return guardado;
        return calculoService.calcularMontoAcumulado(item, avances.getOrDefault(item.getId(), BigDecimal.ZERO));
    }
    private BigDecimal porcentaje(BigDecimal parte, BigDecimal total) { return total.signum() == 0 ? BigDecimal.ZERO : parte.multiply(BigDecimal.valueOf(100)).divide(total, 6, java.math.RoundingMode.HALF_UP).divide(BigDecimal.valueOf(100), 6, java.math.RoundingMode.HALF_UP); }
    private BigDecimal cero(BigDecimal n) { return n == null ? BigDecimal.ZERO : n; }
    private Object valor(String s) { return s == null ? "" : s; }
    private String nombreProveedor(OrdenCompra oc) { return oc.getProveedorEntidad() == null ? "" : valor(oc.getProveedorEntidad().getNombre()).toString(); }
    private String cuitProveedor(OrdenCompra oc) { return oc.getProveedorEntidad() == null ? "" : valor(oc.getProveedorEntidad().getCuit()).toString(); }

    private String hoja(List<List<Object>> filas, int columnas, int[] moneda, int[] porcentaje, int[] fechas) {
        StringBuilder xml = new StringBuilder("<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?><worksheet xmlns=\"http://schemas.openxmlformats.org/spreadsheetml/2006/main\"><sheetViews><sheetView workbookViewId=\"0\"><pane ySplit=\"1\" topLeftCell=\"A2\" activePane=\"bottomLeft\" state=\"frozen\"/></sheetView></sheetViews><sheetFormatPr defaultRowHeight=\"15\"/><cols>");
        for (int c = 0; c < columnas; c++) {
            int largo = 12;
            for (List<Object> fila : filas) if (c < fila.size() && fila.get(c) != null) largo = Math.max(largo, fila.get(c).toString().length());
            double ancho = Math.max(12, Math.min(c == 5 && columnas == 19 ? 48 : 36, largo + 2));
            xml.append("<col min=\"").append(c + 1).append("\" max=\"").append(c + 1).append("\" width=\"").append(ancho).append("\" customWidth=\"1\"/>");
        }
        xml.append("</cols><sheetData>");
        for (int r = 0; r < filas.size(); r++) {
            xml.append("<row r=\"").append(r + 1).append("\">");
            List<Object> fila = filas.get(r);
            for (int c = 0; c < fila.size(); c++) {
                Object v = fila.get(c);
                String ref = columna(c + 1) + (r + 1);
                if (r == 0) xml.append("<c r=\"").append(ref).append("\" s=\"1\" t=\"inlineStr\"><is><t>").append(xml(String.valueOf(v))).append("</t></is></c>");
                else if (v == null || v.toString().isBlank()) continue;
                else if (v instanceof LocalDate d) xml.append("<c r=\"").append(ref).append("\" s=\"4\"><v>").append(d.toEpochDay() + 25569).append("</v></c>");
                else if (v instanceof BigDecimal n) {
                    int style = contiene(porcentaje, c + 1) ? 3 : contiene(moneda, c + 1) ? 2 : 0;
                    xml.append("<c r=\"").append(ref).append("\" s=\"").append(style).append("\"><v>").append(n.stripTrailingZeros().toPlainString()).append("</v></c>");
                } else if (v instanceof Number n) xml.append("<c r=\"").append(ref).append("\"><v>").append(n).append("</v></c>");
                else xml.append("<c r=\"").append(ref).append("\" t=\"inlineStr\"><is><t xml:space=\"preserve\">").append(xml(v.toString())).append("</t></is></c>");
            }
            xml.append("</row>");
        }
        String end = columna(columnas) + filas.size();
        return xml.append("</sheetData><autoFilter ref=\"A1:").append(end).append("\"/></worksheet>").toString();
    }
    private boolean contiene(int[] valores, int buscar) { for (int v : valores) if (v == buscar) return true; return false; }
    private String columna(int numero) { StringBuilder s = new StringBuilder(); while (numero > 0) { int resto = (numero - 1) % 26; s.insert(0, (char) ('A' + resto)); numero = (numero - 1) / 26; } return s.toString(); }
    private String xml(String s) { StringBuilder out = new StringBuilder(); s.codePoints().filter(cp -> cp == 9 || cp == 10 || cp == 13 || cp >= 32).forEach(cp -> { switch (cp) { case '&' -> out.append("&amp;"); case '<' -> out.append("&lt;"); case '>' -> out.append("&gt;"); case '"' -> out.append("&quot;"); case '\'' -> out.append("&apos;"); default -> out.appendCodePoint(cp); } }); return out.toString(); }
    private void entrada(ZipOutputStream zip, String ruta, String contenido) throws IOException { zip.putNextEntry(new ZipEntry(ruta)); zip.write(contenido.getBytes(java.nio.charset.StandardCharsets.UTF_8)); zip.closeEntry(); }
}
