package com.obra.certificaciones.material.controller;

import com.obra.certificaciones.material.service.AnalisisMaterialesService;
import com.obra.certificaciones.obra.service.ObraService;
import jakarta.servlet.http.HttpSession;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;

import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Map;

@Controller
@RequestMapping("/materiales/analisis")
public class AnalisisMaterialesController {
    private final AnalisisMaterialesService analisisService;
    private final ObraService obraService;

    public AnalisisMaterialesController(AnalisisMaterialesService analisisService, ObraService obraService) {
        this.analisisService = analisisService;
        this.obraService = obraService;
    }

    @GetMapping
    public String mostrar(@RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate desde,
                          @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate hasta,
                          @RequestParam(required = false) Long proveedorId,
                          @RequestParam(required = false) String material,
                          HttpSession session,
                          Model model) {
        LocalDate hoy = LocalDate.now(ZoneId.of("America/Argentina/Buenos_Aires"));
        LocalDate inicio = desde == null ? hoy.minusMonths(11).withDayOfMonth(1) : desde;
        LocalDate fin = hasta == null ? hoy : hasta;
        if (inicio.isAfter(fin)) {
            LocalDate temporal = inicio;
            inicio = fin;
            fin = temporal;
        }
        Map<String, Object> analisis = analisisService.analizar(obraService.obraActiva(session), inicio, fin, proveedorId, material);
        model.addAttribute("analisis", analisis);
        return "material/analisis";
    }
}
