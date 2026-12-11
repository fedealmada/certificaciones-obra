package com.obra.certificaciones.controlrubro.config;

import com.obra.certificaciones.controlrubro.entity.ControlRubroEstimacion;
import com.obra.certificaciones.controlrubro.repository.ControlRubroEstimacionRepository;
import com.obra.certificaciones.obra.service.ObraService;
import com.obra.certificaciones.rubro.entity.Rubro;
import com.obra.certificaciones.rubro.repository.RubroRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.boot.ApplicationRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.text.Normalizer;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

@Configuration
@RequiredArgsConstructor
public class ControlRubroTechosIniciales {
    private final RubroRepository rubroRepository;
    private final ControlRubroEstimacionRepository estimacionRepository;
    private final ObraService obraService;

    @Bean
    ApplicationRunner cargarPresupuestosBasePorRubro() {
        return args -> cargarPresupuestos();
    }

    @Transactional
    void cargarPresupuestos() {
        var obra = obraService.asegurarObraInicial();
        Map<String, BigDecimal> presupuestos = presupuestosPorNombre();
        List<Rubro> rubros = rubroRepository.findAllByOrderByCodigoAscNombreAsc();
        for (Rubro rubro : rubros) {
            BigDecimal presupuesto = presupuestos.get(normalizar(rubro.getNombre()));
            if (presupuesto == null) {
                continue;
            }

            boolean inicializado = rubro.getPresupuestoBase() == null;
            if (inicializado) {
                rubro.setPresupuestoBase(presupuesto);
                rubroRepository.save(rubro);
            }

            // Mantiene sincronizado el módulo de control existente con el dato del rubro.
            ControlRubroEstimacion estimacion = estimacionRepository.findByObraIdAndRubroId(obra.getId(), rubro.getId())
                    .orElseGet(() -> {
                        ControlRubroEstimacion nueva = new ControlRubroEstimacion();
                        nueva.setObra(obra);
                        nueva.setRubro(rubro);
                        return nueva;
                    });
            if (inicializado || estimacion.getTechoDireccion() == null) {
                estimacion.setTechoDireccion(rubro.getPresupuestoBase());
                estimacionRepository.save(estimacion);
            }
        }

        // Conserva techos que ya se habían cargado manualmente antes de añadir el campo al rubro.
        for (ControlRubroEstimacion estimacion : estimacionRepository.findByObraId(obra.getId())) {
            Rubro rubro = estimacion.getRubro();
            if (rubro != null && rubro.getPresupuestoBase() == null && estimacion.getTechoDireccion() != null) {
                rubro.setPresupuestoBase(estimacion.getTechoDireccion());
                rubroRepository.save(rubro);
            }
        }
    }

    private Map<String, BigDecimal> presupuestosPorNombre() {
        Map<String, BigDecimal> valores = new LinkedHashMap<>();
        agregar(valores, "Excavación y Estructura", "130893956");
        agregar(valores, "Puesta a Tierra", "14610216");
        agregar(valores, "Mampostería", "35079730");
        agregar(valores, "Albañilería", "62693422", "Albañilería General");
        agregar(valores, "Revoques", "575107219");
        agregar(valores, "Contrapisos y Carpetas", "300060703");
        agregar(valores, "Aislaciones e Impermeabilizaciones", "368636500");
        agregar(valores, "Colocación Revestimientos (sin provisión)", "111230280", "Colocación de Revestimientos (sin provisión)");
        agregar(valores, "Cielorrasos", "84903360");
        agregar(valores, "Pintura", "397208022");
        agregar(valores, "Colocación de Pisos (sin provisión)", "243354257", "Colocación Pisos (sin provisión)");
        agregar(valores, "Herrerías", "515512401", "Herrería");
        agregar(valores, "Artefactos Sanitarios y Grifería", "215358879", "Artefactos Sanitarios y Griferías");
        agregar(valores, "Movimiento de Suelo en Sub-Suelo", "0", "Movimiento de Suelo Sub-Suelo");
        agregar(valores, "Señalética", "3363070");
        agregar(valores, "Instalación Sanitaria", "706139338");
        agregar(valores, "Instalación Eléctrica", "834997574");
        agregar(valores, "Instalación Termomecánica y Extracciones", "211226183", "Instalación Termomecánica");
        agregar(valores, "Carpinterías Fachada", "627575669");
        agregar(valores, "Carpinterías Interiores", "236850723");
        agregar(valores, "Ascensores", "142880099");
        agregar(valores, "Corrientes Débiles", "181159379");
        agregar(valores, "Pisos y Revestimientos", "238356552");
        agregar(valores, "Muebles de Cocina, Placard y Vanitory", "315023510", "Muebles de Cocina y Frentes de Placard", "Muebles Cocina y Frentes Placard");
        agregar(valores, "Marmolería y Granitos", "162234796");
        agregar(valores, "Artefactos de Iluminación", "58122569");
        agregar(valores, "Equipos ITM (Multi Split + Extracción Cocinas)", "383475690", "Equipos ITM");
        return valores;
    }

    private void agregar(Map<String, BigDecimal> valores, String nombre, String monto, String... alias) {
        BigDecimal presupuesto = new BigDecimal(monto);
        valores.put(normalizar(nombre), presupuesto);
        for (String nombreAlternativo : alias) {
            valores.put(normalizar(nombreAlternativo), presupuesto);
        }
    }

    private String normalizar(String valor) {
        if (valor == null) {
            return "";
        }
        return Normalizer.normalize(valor, Normalizer.Form.NFD).replaceAll("\\p{M}", "")
                .toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9 ]", " ").replaceAll("\\s+", " ").trim();
    }
}
