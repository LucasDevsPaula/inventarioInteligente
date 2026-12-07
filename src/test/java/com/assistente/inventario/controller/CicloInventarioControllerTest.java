package com.assistente.inventario.controller;

import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.assistente.inventario.dto.AtivoCicloResponse;
import com.assistente.inventario.dto.CicloInventarioResponse;
import com.assistente.inventario.errors.RecursoNaoEncontradoException;
import com.assistente.inventario.model.CicloInventario;
import com.assistente.inventario.service.CicloInventarioService;
import com.assistente.inventario.service.InventarioService;
import java.time.LocalDateTime;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

@WebMvcTest(CicloInventarioController.class)
class CicloInventarioControllerTest {

  @Autowired private MockMvc mvc;
  @MockitoBean private CicloInventarioService cicloService;
  @MockitoBean private InventarioService inventarioService;

  @Test
  void criarRetorna201() throws Exception {
    when(cicloService.criar("Ciclo 2"))
        .thenReturn(new CicloInventarioResponse(2L, "Ciclo 2", LocalDateTime.now(), 0L));

    mvc.perform(
            post("/api/inventario/ciclos")
                .contentType("application/json")
                .content("{\"nome\":\"Ciclo 2\"}"))
        .andExpect(status().isCreated())
        .andExpect(jsonPath("$.id").value(2))
        .andExpect(jsonPath("$.totalAtivos").value(0));
  }

  @Test
  void listarRetornaCiclos() throws Exception {
    when(cicloService.listar())
        .thenReturn(List.of(new CicloInventarioResponse(1L, "Ciclo 1", LocalDateTime.now(), 612L)));

    mvc.perform(get("/api/inventario/ciclos"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$[0].totalAtivos").value(612));
  }

  @Test
  void exportarCicloDevolveXlsx() throws Exception {
    CicloInventario ciclo = CicloInventario.builder().id(1L).nome("Ciclo 1").build();
    when(cicloService.buscar(1L)).thenReturn(ciclo);
    when(inventarioService.exportarExcel(anyLong())).thenReturn(new byte[] {1, 2, 3});

    mvc.perform(get("/api/inventario/ciclos/1/exportar-excel"))
        .andExpect(status().isOk())
        .andExpect(header().string("Content-Disposition", "attachment; filename=inventario_ciclo_1.xlsx"));
  }

  @Test
  void exportarCicloInexistenteRetorna404() throws Exception {
    when(cicloService.buscar(99L))
        .thenThrow(new RecursoNaoEncontradoException("Ciclo não encontrado: 99"));

    mvc.perform(get("/api/inventario/ciclos/99/exportar-excel"))
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.status").value(404));
  }

  @Test
  void listarAtivosComFiltroTemFotoFalse() throws Exception {
    when(cicloService.listarAtivos(1L, false))
        .thenReturn(
            List.of(
                new AtivoCicloResponse(
                    2L, "MONITOR", null, null, "P2", null, "100", "Ana", "Estoque", false)));

    mvc.perform(get("/api/inventario/ciclos/1/ativos").param("temFoto", "false"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$[0].ativoId").value(2))
        .andExpect(jsonPath("$[0].temFoto").value(false));
  }
}
