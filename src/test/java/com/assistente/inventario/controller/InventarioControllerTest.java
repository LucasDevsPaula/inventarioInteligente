package com.assistente.inventario.controller;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.assistente.inventario.dto.FotoAtivoResponse;
import com.assistente.inventario.errors.RecursoNaoEncontradoException;
import com.assistente.inventario.service.CicloInventarioService;
import com.assistente.inventario.service.FotoStorageService;
import com.assistente.inventario.service.InventarioService;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

@WebMvcTest(InventarioController.class)
class InventarioControllerTest {

  @Autowired private MockMvc mvc;
  @MockitoBean private InventarioService inventarioService;
  @MockitoBean private FotoStorageService fotoStorageService;
  @MockitoBean private CicloInventarioService cicloService;

  private MockMultipartFile foto() {
    return new MockMultipartFile("fotos", "a.jpg", "image/jpeg", new byte[] {1, 2});
  }

  @Test
  void anexarFotosDevolveOResultado() throws Exception {
    when(inventarioService.anexarFotos(eq(7L), any()))
        .thenReturn(new FotoAtivoResponse(7L, true, List.of("X.jpg"), List.of("/f/X.jpg"), 1));

    mvc.perform(multipart("/api/inventario/ativos/7/fotos").file(foto()))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.ativoId").value(7))
        .andExpect(jsonPath("$.temFoto").value(true))
        .andExpect(jsonPath("$.nomesArquivos[0]").value("X.jpg"));
  }

  @Test
  void anexarFotosAtivoInexistenteRetorna404() throws Exception {
    when(inventarioService.anexarFotos(eq(99L), any()))
        .thenThrow(new RecursoNaoEncontradoException("Ativo não encontrado: 99"));

    mvc.perform(multipart("/api/inventario/ativos/99/fotos").file(foto()))
        .andExpect(status().isNotFound());
  }

  @Test
  void anexarFotosSemArquivoRetorna400() throws Exception {
    when(inventarioService.anexarFotos(eq(7L), any()))
        .thenThrow(new IllegalArgumentException("Envie pelo menos uma foto."));

    mvc.perform(multipart("/api/inventario/ativos/7/fotos").file(foto()))
        .andExpect(status().isBadRequest());
  }
}
