package com.assistente.inventario.controller;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.assistente.inventario.dto.ImportacaoResponse;
import com.assistente.inventario.service.ImportacaoPlanilhaService;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

@WebMvcTest(ImportacaoController.class)
class ImportacaoControllerTest {

  @Autowired private MockMvc mvc;
  @MockitoBean private ImportacaoPlanilhaService importacaoService;

  @Test
  void importarDevolveRelatorio() throws Exception {
    when(importacaoService.importar(any(), anyLong(), any(), anyBoolean()))
        .thenReturn(
            new ImportacaoResponse(
                true, 2L, 1L, "Ciclo 1", null, 1, 1, 0, 0, 0, 1, 0, 0, java.util.Map.of(), java.util.Map.of(), List.of(), List.of()));
    MockMultipartFile arquivo =
        new MockMultipartFile("arquivo", "inv.xlsx", "application/octet-stream", new byte[] {1});

    mvc.perform(
            multipart("/api/inventario/importacao")
                .file(arquivo)
                .param("cicloId", "2")
                .param("simular", "true"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.simulacao").value(true))
        .andExpect(jsonPath("$.cicloOrigemId").value(1))
        .andExpect(jsonPath("$.precisamFoto").value(1));
  }

  @Test
  void modeloDevolveXlsx() throws Exception {
    when(importacaoService.gerarModelo()).thenReturn(new byte[] {1, 2});

    mvc.perform(get("/api/inventario/importacao/modelo"))
        .andExpect(status().isOk())
        .andExpect(
            header().string("Content-Disposition", "attachment; filename=modelo_importacao.xlsx"));
  }
}
