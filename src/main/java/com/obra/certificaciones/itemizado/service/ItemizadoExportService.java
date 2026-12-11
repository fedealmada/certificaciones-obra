package com.obra.certificaciones.itemizado.service;

import com.lowagie.text.Document;
import com.lowagie.text.Element;
import com.lowagie.text.Font;
import com.lowagie.text.PageSize;
import com.lowagie.text.Paragraph;
import com.lowagie.text.Phrase;
import com.lowagie.text.pdf.PdfPCell;
import com.lowagie.text.pdf.PdfPTable;
import com.lowagie.text.pdf.PdfWriter;
import com.obra.certificaciones.itemizado.dto.ItemizadoItemFila;
import com.obra.certificaciones.itemizado.dto.ItemizadoNodo;
import com.obra.certificaciones.itemizado.dto.ItemizadoVista;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.awt.Color;
import java.io.ByteArrayOutputStream;
import java.math.BigDecimal;
import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.HashMap;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

@Service
@RequiredArgsConstructor
public class ItemizadoExportService {

    private static final String[] ENCABEZADOS = {
            "Codigo", "Item", "Rubro / Item", "OC", "Unidad", "Cantidad",
            "Precio Unitario", "Mano de Obra", "Materiales", "Total"
    };
    private static final String[] ENCABEZADOS_AVANCES = {
            "Nivel", "Tipo", "Codigo", "Rubro", "Item OC", "OC", "Proveedor", "Detalle",
            "Unidad", "Cantidad", "Importe Mano de Obra", "Materiales Vinculados", "Total Item",
            "Avance %", "Monto Certificado", "Saldo Pendiente", "Estado"
    };
    private static final float[] ANCHOS_PDF = {8, 8, 34, 7, 7, 8, 10, 10, 10, 10};
    private static final DateTimeFormatter FECHA_ARCHIVO = DateTimeFormatter.ofPattern("yyyyMMdd");
    private final DecimalFormat formatoNumero = new DecimalFormat("#,##0.00", simbolosArgentinos());

    public byte[] generarExcelRubros(ItemizadoVista itemizado, Map<Long, BigDecimal> montosCertificadosPorItem) {
        List<List<Object>> filas = new ArrayList<>();
        filas.add(List.of("Nivel", "Código", "Rubro / categoría", "Categoría padre", "Mano de obra estimada ($)", "Avance ejecutado (%)", "Monto ejecutado ($)", "Presupuesto base ($)", "Saldo tras certificar ($)", "Diferencia vs. mano de obra estimada ($)", "Estado presupuesto"));

        Map<Long, BigDecimal> ejecutadosPorRubro = new HashMap<>();
        Map<Long, BigDecimal> presupuestosPorRubro = new HashMap<>();
        Map<Long, Boolean> conPresupuestoPorRubro = new HashMap<>();
        BigDecimal manoObraRaices = BigDecimal.ZERO;
        BigDecimal ejecutadoRaices = BigDecimal.ZERO;
        for (ItemizadoNodo raiz : itemizado.raices()) {
            BigDecimal ejecutadoRaiz = acumularEjecutado(raiz, montosCertificadosPorItem, ejecutadosPorRubro);
            acumularPresupuesto(raiz, presupuestosPorRubro, conPresupuestoPorRubro);
            manoObraRaices = manoObraRaices.add(seguro(raiz.getTotalManoObra()));
            ejecutadoRaices = ejecutadoRaices.add(ejecutadoRaiz);
            agregarFilasRubro(raiz, "", ejecutadosPorRubro, presupuestosPorRubro, conPresupuestoPorRubro, filas);
        }

        BigDecimal avanceObra = manoObraRaices.signum() == 0
                ? null
                : ejecutadoRaices.divide(manoObraRaices, 8, java.math.RoundingMode.HALF_UP);
        BigDecimal presupuestoObra = itemizado.raices().stream()
                .map(raiz -> seguro(presupuestosPorRubro.get(raiz.getRubro().getId())))
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal pendienteRaices = presupuestoObra.subtract(ejecutadoRaices);
        BigDecimal diferenciaObra = presupuestoObra.subtract(manoObraRaices);
        boolean obraConPresupuesto = itemizado.raices().stream()
                .anyMatch(raiz -> conPresupuestoPorRubro.getOrDefault(raiz.getRubro().getId(), false));
        filas.add(java.util.Arrays.asList("", "", "TOTAL OBRA", "Solo rubros de nivel 1", manoObraRaices, avanceObra, ejecutadoRaices, obraConPresupuesto ? presupuestoObra : null, obraConPresupuesto ? pendienteRaices : null, obraConPresupuesto ? diferenciaObra : null, obraConPresupuesto ? estadoPresupuesto(diferenciaObra) : "Sin presupuesto"));

        try {
            ByteArrayOutputStream bytes = new ByteArrayOutputStream();
            try (ZipOutputStream zip = new ZipOutputStream(bytes, java.nio.charset.StandardCharsets.UTF_8)) {
                agregarEntrada(zip, "[Content_Types].xml", "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?><Types xmlns=\"http://schemas.openxmlformats.org/package/2006/content-types\"><Default Extension=\"rels\" ContentType=\"application/vnd.openxmlformats-package.relationships+xml\"/><Default Extension=\"xml\" ContentType=\"application/xml\"/><Override PartName=\"/xl/workbook.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.spreadsheetml.sheet.main+xml\"/><Override PartName=\"/xl/styles.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.spreadsheetml.styles+xml\"/><Override PartName=\"/xl/worksheets/sheet1.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.spreadsheetml.worksheet+xml\"/></Types>");
                agregarEntrada(zip, "_rels/.rels", "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?><Relationships xmlns=\"http://schemas.openxmlformats.org/package/2006/relationships\"><Relationship Id=\"rId1\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument\" Target=\"xl/workbook.xml\"/></Relationships>");
                agregarEntrada(zip, "xl/workbook.xml", "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?><workbook xmlns=\"http://schemas.openxmlformats.org/spreadsheetml/2006/main\" xmlns:r=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships\"><sheets><sheet name=\"Resumen rubros\" sheetId=\"1\" r:id=\"rId1\"/></sheets></workbook>");
                agregarEntrada(zip, "xl/_rels/workbook.xml.rels", "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?><Relationships xmlns=\"http://schemas.openxmlformats.org/package/2006/relationships\"><Relationship Id=\"rId1\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/worksheet\" Target=\"worksheets/sheet1.xml\"/><Relationship Id=\"rId2\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/styles\" Target=\"styles.xml\"/></Relationships>");
                agregarEntrada(zip, "xl/styles.xml", estilosExcelRubros());
                agregarEntrada(zip, "xl/worksheets/sheet1.xml", hojaExcelRubros(filas));
            }
            return bytes.toByteArray();
        } catch (Exception ex) {
            throw new IllegalStateException("No se pudo generar el Excel de rubros del itemizado.", ex);
        }
    }

    private BigDecimal acumularEjecutado(ItemizadoNodo nodo,
                                          Map<Long, BigDecimal> montosCertificadosPorItem,
                                          Map<Long, BigDecimal> ejecutadosPorRubro) {
        BigDecimal ejecutado = nodo.getItems().stream()
                .filter(item -> !item.esManual())
                .map(item -> seguro(montosCertificadosPorItem.get(item.manoObra().getId())))
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        for (ItemizadoNodo hijo : nodo.getHijos()) {
            ejecutado = ejecutado.add(acumularEjecutado(hijo, montosCertificadosPorItem, ejecutadosPorRubro));
        }
        ejecutadosPorRubro.put(nodo.getRubro().getId(), ejecutado);
        return ejecutado;
    }

    private BigDecimal acumularPresupuesto(ItemizadoNodo nodo,
                                            Map<Long, BigDecimal> presupuestosPorRubro,
                                            Map<Long, Boolean> conPresupuestoPorRubro) {
        BigDecimal presupuesto = seguro(nodo.getRubro().getPresupuestoBase());
        boolean asignado = nodo.getRubro().getPresupuestoBase() != null;
        for (ItemizadoNodo hijo : nodo.getHijos()) {
            presupuesto = presupuesto.add(acumularPresupuesto(hijo, presupuestosPorRubro, conPresupuestoPorRubro));
            asignado = asignado || conPresupuestoPorRubro.getOrDefault(hijo.getRubro().getId(), false);
        }
        presupuestosPorRubro.put(nodo.getRubro().getId(), presupuesto);
        conPresupuestoPorRubro.put(nodo.getRubro().getId(), asignado);
        return presupuesto;
    }

    private void agregarFilasRubro(ItemizadoNodo nodo,
                                   String rutaPadre,
                                   Map<Long, BigDecimal> ejecutadosPorRubro,
                                   Map<Long, BigDecimal> presupuestosPorRubro,
                                   Map<Long, Boolean> conPresupuestoPorRubro,
                                   List<List<Object>> filas) {
        BigDecimal manoObra = seguro(nodo.getTotalManoObra());
        BigDecimal ejecutado = seguro(ejecutadosPorRubro.get(nodo.getRubro().getId()));
        BigDecimal avance = manoObra.signum() == 0 ? null : ejecutado.divide(manoObra, 8, java.math.RoundingMode.HALF_UP);
        BigDecimal presupuesto = seguro(presupuestosPorRubro.get(nodo.getRubro().getId()));
        BigDecimal diferencia = presupuesto.subtract(manoObra);
        boolean tienePresupuesto = conPresupuestoPorRubro.getOrDefault(nodo.getRubro().getId(), false);
        filas.add(java.util.Arrays.asList(
                nodo.getNivel() + 1,
                texto(nodo.getRubro().getCodigo()),
                texto(nodo.getRubro().getNombre()),
                rutaPadre,
                manoObra,
                avance,
                ejecutado,
                tienePresupuesto ? presupuesto : null,
                tienePresupuesto ? presupuesto.subtract(ejecutado) : null,
                tienePresupuesto ? diferencia : null,
                tienePresupuesto ? estadoPresupuesto(diferencia) : "Sin presupuesto"
        ));
        String rutaActual = rutaPadre.isBlank()
                ? nodo.getRubro().getNombreCompleto()
                : rutaPadre + " / " + nodo.getRubro().getNombreCompleto();
        for (ItemizadoNodo hijo : nodo.getHijos()) {
            agregarFilasRubro(hijo, rutaActual, ejecutadosPorRubro, presupuestosPorRubro, conPresupuestoPorRubro, filas);
        }
    }

    private String estadoPresupuesto(BigDecimal diferencia) {
        if (diferencia.signum() > 0) return "A favor";
        if (diferencia.signum() < 0) return "En contra";
        return "Equilibrado";
    }

    private String hojaExcelRubros(List<List<Object>> filas) {
        int filaEncabezado = 4;
        int filaTotal = filaEncabezado + filas.size() - 1;
        StringBuilder xml = new StringBuilder("<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?><worksheet xmlns=\"http://schemas.openxmlformats.org/spreadsheetml/2006/main\"><sheetPr><outlinePr summaryBelow=\"1\" summaryRight=\"1\"/></sheetPr><sheetViews><sheetView workbookViewId=\"0\" showGridLines=\"0\"><pane ySplit=\"4\" topLeftCell=\"A5\" activePane=\"bottomLeft\" state=\"frozen\"/></sheetView></sheetViews><sheetFormatPr defaultRowHeight=\"15\"/>");
        xml.append("<cols>");
        double[] anchos = {9, 12, 38, 44, 22, 19, 20, 21, 24, 36, 17};
        for (int i = 0; i < anchos.length; i++) {
            xml.append("<col min=\"").append(i + 1).append("\" max=\"").append(i + 1).append("\" width=\"").append(anchos[i]).append("\" customWidth=\"1\"/>");
        }
        xml.append("</cols><sheetData>");
        agregarFilaSimple(xml, 1, List.of("Itemizado por rubro"), 1);
        agregarFilaSimple(xml, 2, List.of("El saldo es presupuesto base menos monto certificado. La diferencia es presupuesto base menos mano de obra estimada. Los rubros incluyen subrubros; el total suma solo el nivel 1."), 2);
        agregarFilaSimple(xml, 4, filas.getFirst(), 3);
        for (int i = 1; i < filas.size(); i++) {
            List<Object> fila = filas.get(i);
            int numeroFila = filaEncabezado + i;
            boolean total = i == filas.size() - 1;
            int nivelRubro = fila.getFirst() instanceof Number nivel ? Math.max(0, nivel.intValue() - 1) : -1;
            xml.append("<row r=\"").append(numeroFila).append("\"");
            if (nivelRubro >= 0) {
                xml.append(" outlineLevel=\"").append(Math.min(nivelRubro, 7)).append("\"");
            }
            xml.append(">");
            for (int c = 0; c < fila.size(); c++) {
                Object valor = fila.get(c);
                String referencia = columnaExcel(c + 1) + numeroFila;
                if (valor == null || valor.toString().isBlank()) continue;
                if (valor instanceof BigDecimal numero) {
                    int estilo = (c == 5 ? (total ? 8 : 5) : (c >= 4 && c <= 9 ? (total ? 7 : 4) : 0));
                    celdaExcelNumero(xml, referencia, numero, estilo);
                } else if (valor instanceof Number numero) {
                    celdaExcelNumero(xml, referencia, new BigDecimal(numero.toString()), total ? 6 : 0);
                } else {
                    celdaExcelTexto(xml, referencia, valor.toString(), total ? 6 : 0);
                }
            }
            xml.append("</row>");
        }
        return xml.append("</sheetData><autoFilter ref=\"A4:K").append(filaTotal - 1).append("\"/><pageMargins left=\"0.25\" right=\"0.25\" top=\"0.5\" bottom=\"0.5\" header=\"0.2\" footer=\"0.2\"/><pageSetup orientation=\"landscape\" fitToWidth=\"1\" fitToHeight=\"0\"/></worksheet>").toString();
    }

    private String estilosExcelRubros() {
        return "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?><styleSheet xmlns=\"http://schemas.openxmlformats.org/spreadsheetml/2006/main\"><numFmts count=\"2\"><numFmt numFmtId=\"164\" formatCode=\"&quot;$&quot;#,##0.00\"/><numFmt numFmtId=\"165\" formatCode=\"0.0%\"/></numFmts><fonts count=\"4\"><font><sz val=\"10\"/><name val=\"Arial\"/><family val=\"2\"/></font><font><b/><sz val=\"14\"/><color rgb=\"FF233B50\"/><name val=\"Arial\"/></font><font><i/><sz val=\"9\"/><color rgb=\"FF64748B\"/><name val=\"Arial\"/></font><font><b/><sz val=\"10\"/><color rgb=\"FFFFFFFF\"/><name val=\"Arial\"/></font></fonts><fills count=\"3\"><fill><patternFill patternType=\"none\"/></fill><fill><patternFill patternType=\"gray125\"/></fill><fill><patternFill patternType=\"solid\"><fgColor rgb=\"FF233B50\"/><bgColor indexed=\"64\"/></patternFill></fill></fills><borders count=\"2\"><border><left/><right/><top/><bottom/><diagonal/></border><border><left/><right/><top/><bottom style=\"thin\"><color rgb=\"FFCBD5E1\"/></bottom><diagonal/></border></borders><cellStyleXfs count=\"1\"><xf numFmtId=\"0\" fontId=\"0\" fillId=\"0\" borderId=\"0\"/></cellStyleXfs><cellXfs count=\"9\"><xf numFmtId=\"0\" fontId=\"0\" fillId=\"0\" borderId=\"0\" xfId=\"0\"/><xf numFmtId=\"0\" fontId=\"1\" fillId=\"0\" borderId=\"1\" xfId=\"0\"/><xf numFmtId=\"0\" fontId=\"2\" fillId=\"0\" borderId=\"0\" xfId=\"0\"/><xf numFmtId=\"0\" fontId=\"3\" fillId=\"2\" borderId=\"0\" xfId=\"0\" applyFont=\"1\" applyFill=\"1\"/><xf numFmtId=\"164\" fontId=\"0\" fillId=\"0\" borderId=\"0\" xfId=\"0\" applyNumberFormat=\"1\"/><xf numFmtId=\"165\" fontId=\"0\" fillId=\"0\" borderId=\"0\" xfId=\"0\" applyNumberFormat=\"1\"/><xf numFmtId=\"0\" fontId=\"0\" fillId=\"0\" borderId=\"1\" xfId=\"0\" applyBorder=\"1\"/><xf numFmtId=\"164\" fontId=\"0\" fillId=\"0\" borderId=\"1\" xfId=\"0\" applyNumberFormat=\"1\" applyBorder=\"1\"/><xf numFmtId=\"165\" fontId=\"0\" fillId=\"0\" borderId=\"1\" xfId=\"0\" applyNumberFormat=\"1\" applyBorder=\"1\"/></cellXfs></styleSheet>";
    }

    private void agregarFilaSimple(StringBuilder xml, int numeroFila, List<?> valores, int estilo) {
        xml.append("<row r=\"").append(numeroFila).append("\">");
        for (int c = 0; c < valores.size(); c++) {
            celdaExcelTexto(xml, columnaExcel(c + 1) + numeroFila, valores.get(c).toString(), estilo);
        }
        xml.append("</row>");
    }

    private void celdaExcelTexto(StringBuilder xml, String referencia, String valor, int estilo) {
        xml.append("<c r=\"").append(referencia).append("\" s=\"").append(estilo).append("\" t=\"inlineStr\"><is><t xml:space=\"preserve\">")
                .append(escaparXml(valor)).append("</t></is></c>");
    }

    private void celdaExcelNumero(StringBuilder xml, String referencia, BigDecimal valor, int estilo) {
        xml.append("<c r=\"").append(referencia).append("\" s=\"").append(estilo).append("\"><v>")
                .append(valor.stripTrailingZeros().toPlainString()).append("</v></c>");
    }

    private String escaparXml(String valor) {
        StringBuilder seguro = new StringBuilder();
        valor.codePoints().filter(cp -> cp == 9 || cp == 10 || cp == 13 || cp >= 32).forEach(cp -> {
            switch (cp) {
                case '&' -> seguro.append("&amp;");
                case '<' -> seguro.append("&lt;");
                case '>' -> seguro.append("&gt;");
                case '"' -> seguro.append("&quot;");
                case '\'' -> seguro.append("&apos;");
                default -> seguro.appendCodePoint(cp);
            }
        });
        return seguro.toString();
    }

    private String columnaExcel(int numero) {
        StringBuilder columna = new StringBuilder();
        while (numero > 0) {
            int resto = (numero - 1) % 26;
            columna.insert(0, (char) ('A' + resto));
            numero = (numero - 1) / 26;
        }
        return columna.toString();
    }

    private BigDecimal seguro(BigDecimal valor) { return valor == null ? BigDecimal.ZERO : valor; }

    private void agregarEntrada(ZipOutputStream zip, String nombre, String contenido) throws java.io.IOException {
        zip.putNextEntry(new ZipEntry(nombre));
        zip.write(contenido.getBytes(java.nio.charset.StandardCharsets.UTF_8));
        zip.closeEntry();
    }

    public byte[] generarPdf(ItemizadoVista itemizado) {
        try (ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            Document document = new Document(PageSize.A4.rotate(), 18, 18, 18, 18);
            PdfWriter.getInstance(document, out);
            document.open();

            Font titulo = new Font(Font.HELVETICA, 14, Font.BOLD, Color.BLACK);
            Font subtitulo = new Font(Font.HELVETICA, 8, Font.NORMAL, Color.DARK_GRAY);
            document.add(new Paragraph("Itemizado de Obra", titulo));
            document.add(new Paragraph("Exportado el " + LocalDate.now().format(DateTimeFormatter.ofPattern("dd/MM/yyyy")), subtitulo));
            document.add(new Paragraph(" "));

            PdfPTable tabla = new PdfPTable(ENCABEZADOS.length);
            tabla.setWidthPercentage(100);
            tabla.setWidths(ANCHOS_PDF);
            for (String encabezado : ENCABEZADOS) {
                tabla.addCell(celdaPdf(encabezado, Color.decode("#18202a"), Color.WHITE, true, Element.ALIGN_CENTER));
            }

            for (ItemizadoNodo nodo : itemizado.nodos()) {
                Color fondo = nodo.getNivel() == 0 ? Color.decode("#1d6b3a") : nodo.getNivel() == 1 ? Color.decode("#dff1df") : Color.decode("#fff7cc");
                Color texto = nodo.getNivel() == 0 ? Color.WHITE : Color.BLACK;
                agregarFilaPdf(tabla, fondo, texto, true, List.of(
                        texto(nodo.getRubro().getCodigo()), "", conIndentacion(nodo.getNivel(), nodo.getRubro().getNombre()),
                        "", "", "", "", formato(nodo.getTotalManoObra()), formato(nodo.getTotalMateriales()), formato(nodo.getTotalGeneral())
                ));
                for (ItemizadoItemFila item : nodo.getItems()) {
                    agregarFilaPdf(tabla, Color.WHITE, Color.BLACK, false, List.of(
                            texto(item.codigoItemizado()),
                            texto(item.item()),
                            conIndentacion(nodo.getNivel() + 1, item.detalle()),
                            texto(item.ocNumero()),
                            texto(item.unidad()),
                            formato(item.cantidad()),
                            formato(item.precioUnitario()),
                            formato(item.importeManoObra()),
                            formato(item.totalMateriales()),
                            formato(item.totalGeneral())
                    ));
                }
            }

            PdfPCell total = celdaPdf("TOTAL GENERAL", Color.decode("#18202a"), Color.WHITE, true, Element.ALIGN_RIGHT);
            total.setColspan(7);
            tabla.addCell(total);
            tabla.addCell(celdaPdf(formato(itemizado.totalManoObra()), Color.decode("#18202a"), Color.WHITE, true, Element.ALIGN_RIGHT));
            tabla.addCell(celdaPdf(formato(itemizado.totalMateriales()), Color.decode("#18202a"), Color.WHITE, true, Element.ALIGN_RIGHT));
            tabla.addCell(celdaPdf(formato(itemizado.totalGeneral()), Color.decode("#18202a"), Color.WHITE, true, Element.ALIGN_RIGHT));

            document.add(tabla);
            document.close();
            return out.toByteArray();
        } catch (Exception ex) {
            throw new IllegalStateException("No se pudo generar el PDF del itemizado.", ex);
        }
    }

    public byte[] generarAvancesSheets(ItemizadoVista itemizado, Map<Long, BigDecimal> avancesPorItem) {
        StringBuilder html = new StringBuilder();
        int[] fila = {1};
        List<Integer> rubrosRaiz = new ArrayList<>();
        html.append("""
                <html xmlns:x="urn:schemas-microsoft-com:office:excel">
                <head>
                <meta charset="UTF-8">
                <style>
                table { border-collapse: collapse; font-family: Arial, sans-serif; font-size: 11px; }
                th, td { border: 1px solid #1f2933; padding: 5px; vertical-align: top; }
                th { background: #18202a; color: #ffffff; font-weight: bold; }
                .num { text-align: right; mso-number-format:"0.00"; }
                .pct { text-align: right; mso-number-format:"0.00%"; }
                .root td { background: #1d6b3a; color: #ffffff; font-weight: bold; }
                .middle td { background: #dff1df; font-weight: bold; }
                .leaf td { background: #fff7cc; font-weight: bold; }
                .item td { background: #ffffff; }
                .material td { background: #eef6ff; color: #1f2933; }
                .total td { background: #18202a; color: #ffffff; font-weight: bold; }
                </style>
                </head>
                <body>
                <table>
                """);
        html.append("<tr>");
        for (String encabezado : ENCABEZADOS_AVANCES) {
            html.append("<th>").append(escaparHtml(encabezado)).append("</th>");
        }
        html.append("</tr>");
        for (ItemizadoNodo raiz : itemizado.raices()) {
            rubrosRaiz.add(agregarNodoAvanceHtml(html, raiz, avancesPorItem, fila));
        }
        int totalRow = ++fila[0];
        boolean tieneRubros = !rubrosRaiz.isEmpty();
        html.append("<tr class=\"total\">")
                .append(celda("")).append(celda("TOTAL")).append(celda("")).append(celda("TOTAL GENERAL"))
                .append(celda("")).append(celda("")).append(celda("")).append(celda("")).append(celda("")).append(celda(""))
                .append(celdaFormula(sumarReferencias("K", rubrosRaiz), "num"))
                .append(celdaFormula(sumarReferencias("L", rubrosRaiz), "num"))
                .append(celdaFormula("K" + totalRow + "+L" + totalRow, "num"))
                .append(tieneRubros ? celdaFormula(formulaPorcentaje("O" + totalRow, "K" + totalRow), "pct") : celdaPorcentajePlano(BigDecimal.ZERO))
                .append(celdaFormula(sumarReferencias("O", rubrosRaiz), "num"))
                .append(celdaFormula(formulaSaldo("K" + totalRow, "O" + totalRow), "num"))
                .append(celda(""))
                .append("</tr>");
        html.append("</table></body></html>");
        return html.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8);
    }

    public String nombreArchivo(String extension) {
        return "itemizado-obra-" + LocalDate.now().format(FECHA_ARCHIVO) + "." + extension;
    }

    public String nombreArchivo(String sufijo, String extension) {
        return "itemizado-" + sufijo + "-" + LocalDate.now().format(FECHA_ARCHIVO) + "." + extension;
    }

    private void agregarFilaPdf(PdfPTable tabla, Color fondo, Color texto, boolean negrita, List<String> valores) {
        for (int i = 0; i < valores.size(); i++) {
            int alineacion = i >= 5 ? Element.ALIGN_RIGHT : Element.ALIGN_LEFT;
            tabla.addCell(celdaPdf(valores.get(i), fondo, texto, negrita, alineacion));
        }
    }

    private PdfPCell celdaPdf(String valor, Color fondo, Color texto, boolean negrita, int alineacion) {
        Font fuente = new Font(Font.HELVETICA, 6.5f, negrita ? Font.BOLD : Font.NORMAL, texto);
        PdfPCell celda = new PdfPCell(new Phrase(texto(valor), fuente));
        celda.setBackgroundColor(fondo);
        celda.setHorizontalAlignment(alineacion);
        celda.setVerticalAlignment(Element.ALIGN_TOP);
        celda.setPadding(3);
        celda.setBorderColor(Color.decode("#1f2933"));
        return celda;
    }

    private String celda(String valor) {
        return "<td>" + escaparHtml(valor) + "</td>";
    }

    private String celdaNumeroPlano(BigDecimal valor) {
        if (valor == null) {
            return "<td class=\"num\"></td>";
        }
        String numero = valor.stripTrailingZeros().toPlainString();
        return "<td class=\"num\" x:num=\"" + escaparHtml(numero) + "\">" + escaparHtml(numero) + "</td>";
    }

    private String celdaPorcentajePlano(BigDecimal valor) {
        if (valor == null) {
            return "<td class=\"pct\"></td>";
        }
        BigDecimal porcentaje = valor.divide(BigDecimal.valueOf(100), 8, java.math.RoundingMode.HALF_UP);
        String numero = porcentaje.stripTrailingZeros().toPlainString();
        return "<td class=\"pct\" x:num=\"" + escaparHtml(numero) + "\">" + escaparHtml(numero) + "</td>";
    }

    private String celdaFormula(String formula, String clase) {
        String formulaExcel = "=" + formula;
        return "<td class=\"" + escaparHtml(clase) + "\" x:fmla=\"" + escaparHtml(formulaExcel) + "\">"
                + escaparHtml(formulaExcel)
                + "</td>";
    }

    private String token(String columna, int fila) {
        return "__FORMULA_" + columna + fila + "__";
    }

    private void reemplazarUltimaFormula(StringBuilder html, String token, String formula) {
        int indice = html.lastIndexOf(token);
        if (indice >= 0) {
            html.replace(indice, indice + token.length(), formula);
        }
    }

    private String sumarReferencias(String columna, List<Integer> filas) {
        if (filas.isEmpty()) {
            return "0";
        }
        return filas.stream()
                .map(fila -> columna + fila)
                .collect(java.util.stream.Collectors.joining("+"));
    }

    private String formulaPorcentaje(String certificado, String total) {
        return "IFERROR(" + certificado + "/" + total + ",0)";
    }

    private String formulaSaldo(String total, String certificado) {
        return total + "-" + certificado;
    }

    private String formato(BigDecimal valor) {
        return valor == null ? "" : formatoNumero.format(valor);
    }

    private int agregarNodoAvanceHtml(StringBuilder html,
                                       ItemizadoNodo nodo,
                                       Map<Long, BigDecimal> avancesPorItem,
                                       int[] fila) {
        int rubroRow = ++fila[0];
        List<Integer> filasDirectas = new ArrayList<>();
        String clase = nodo.getNivel() == 0 ? "root" : nodo.getNivel() == 1 ? "middle" : "leaf";
        String tokenK = token("K", rubroRow);
        String tokenL = token("L", rubroRow);
        String tokenM = token("M", rubroRow);
        String tokenN = token("N", rubroRow);
        String tokenO = token("O", rubroRow);
        String tokenP = token("P", rubroRow);
        html.append("<tr class=\"").append(clase).append("\">")
                .append(celda(String.valueOf(nodo.getNivel())))
                .append(celda("Rubro"))
                .append(celda(nodo.getRubro().getCodigo()))
                .append(celda(conIndentacion(nodo.getNivel(), nodo.getRubro().getNombre())))
                .append(celda("")).append(celda("")).append(celda("")).append(celda("")).append(celda("")).append(celda(""))
                .append(celdaFormula(tokenK, "num"))
                .append(celdaFormula(tokenL, "num"))
                .append(celdaFormula(tokenM, "num"))
                .append(celdaFormula(tokenN, "pct"))
                .append(celdaFormula(tokenO, "num"))
                .append(celdaFormula(tokenP, "num"))
                .append(celda(""))
                .append("</tr>");

        for (ItemizadoItemFila item : nodo.getItems()) {
            BigDecimal avanceItem = item.esManual() ? BigDecimal.ZERO : avancesPorItem.getOrDefault(item.manoObra().getId(), BigDecimal.ZERO);
            BigDecimal importeManoObra = item.importeManoObra() == null ? BigDecimal.ZERO : item.importeManoObra();
            int itemRow = ++fila[0];
            filasDirectas.add(itemRow);
            int primerMaterialRow = itemRow + 1;
            String tokenItemL = token("L", itemRow);
            html.append("<tr class=\"item\">")
                    .append(celda(String.valueOf(nodo.getNivel() + 1)))
                    .append(celda("Item"))
                    .append(celda(item.codigoItemizado()))
                    .append(celda(nodo.getRubro().getNombre()))
                    .append(celda(item.item()))
                    .append(celda(item.ocNumero()))
                    .append(celda(item.esManual() ? "Manual" : (item.manoObra().getOrdenCompra().getProveedorEntidad() == null ? "" : item.manoObra().getOrdenCompra().getProveedorEntidad().getNombre())))
                    .append(celda(conIndentacion(nodo.getNivel() + 1, item.detalle())))
                    .append(celda(item.unidad()))
                    .append(celdaNumeroPlano(item.cantidad()))
                    .append(celdaNumeroPlano(importeManoObra))
                    .append(celdaFormula(tokenItemL, "num"))
                    .append(celdaFormula("K" + itemRow + "+L" + itemRow, "num"))
                    .append(celdaPorcentajePlano(avanceItem))
                    .append(celdaFormula("K" + itemRow + "*N" + itemRow, "num"))
                    .append(celdaFormula(formulaSaldo("K" + itemRow, "O" + itemRow), "num"))
                    .append(celda(estadoAvance(avanceItem)))
                    .append("</tr>");

            for (int i = 0; i < item.materiales().size(); i++) {
                var material = item.materiales().get(i);
                int materialRow = ++fila[0];
                html.append("<tr class=\"material\">")
                        .append(celda(String.valueOf(nodo.getNivel() + 2)))
                        .append(celda("Material"))
                        .append(celda(item.codigoItemizado() + ".M" + (i + 1)))
                        .append(celda(nodo.getRubro().getNombre()))
                        .append(celda(material.getItem()))
                        .append(celda(material.getOrdenCompra().getNumero()))
                        .append(celda(material.getOrdenCompra().getProveedorEntidad() == null ? "" : material.getOrdenCompra().getProveedorEntidad().getNombre()))
                        .append(celda(conIndentacion(nodo.getNivel() + 2, material.getDetalle())))
                        .append(celda(material.getUnidad()))
                        .append(celdaNumeroPlano(material.getCantidad()))
                        .append(celdaNumeroPlano(BigDecimal.ZERO))
                        .append(celdaNumeroPlano(material.getImporte()))
                        .append(celdaFormula("K" + materialRow + "+L" + materialRow, "num"))
                        .append(celda(""))
                        .append(celda(""))
                        .append(celda(""))
                        .append(celda("Material vinculado"))
                        .append("</tr>");
            }

            if (!item.materiales().isEmpty()) {
                int ultimoMaterialRow = fila[0];
                reemplazarUltimaFormula(html, tokenItemL, sumarRango("L", primerMaterialRow, ultimoMaterialRow));
            } else {
                reemplazarUltimaFormula(html, tokenItemL, "0");
            }
        }

        for (ItemizadoNodo hijo : nodo.getHijos()) {
            filasDirectas.add(agregarNodoAvanceHtml(html, hijo, avancesPorItem, fila));
        }

        reemplazarUltimaFormula(html, tokenK, sumarReferencias("K", filasDirectas));
        reemplazarUltimaFormula(html, tokenL, sumarReferencias("L", filasDirectas));
        reemplazarUltimaFormula(html, tokenM, "K" + rubroRow + "+L" + rubroRow);
        reemplazarUltimaFormula(html, tokenN, formulaPorcentaje("O" + rubroRow, "K" + rubroRow));
        reemplazarUltimaFormula(html, tokenO, sumarReferencias("O", filasDirectas));
        reemplazarUltimaFormula(html, tokenP, formulaSaldo("K" + rubroRow, "O" + rubroRow));
        return rubroRow;
    }

    private String sumarRango(String columna, int inicio, int fin) {
        List<Integer> filas = new ArrayList<>();
        for (int fila = inicio; fila <= fin; fila++) {
            filas.add(fila);
        }
        return sumarReferencias(columna, filas);
    }

    private String estadoAvance(BigDecimal avance) {
        BigDecimal avanceSeguro = avance == null ? BigDecimal.ZERO : avance;
        if (avanceSeguro.compareTo(BigDecimal.ZERO) <= 0) {
            return "Pendiente";
        }
        if (avanceSeguro.compareTo(BigDecimal.valueOf(100)) >= 0) {
            return "Terminado";
        }
        return "En ejecucion";
    }

    private String conIndentacion(int nivel, String texto) {
        return "   ".repeat(Math.max(0, nivel)) + texto(texto);
    }

    private String texto(String valor) {
        return valor == null ? "" : valor;
    }

    private String escaparHtml(String valor) {
        return texto(valor)
                .replace("&", "&amp;")
                .replace("<", "&lt;")
                .replace(">", "&gt;")
                .replace("\"", "&quot;");
    }

    private static DecimalFormatSymbols simbolosArgentinos() {
        DecimalFormatSymbols symbols = new DecimalFormatSymbols(new Locale("es", "AR"));
        symbols.setDecimalSeparator(',');
        symbols.setGroupingSeparator('.');
        return symbols;
    }
}
