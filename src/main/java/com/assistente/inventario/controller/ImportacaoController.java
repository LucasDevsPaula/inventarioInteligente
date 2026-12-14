package com.assistente.inventario.controller;

import com.assistente.inventario.dto.ImportacaoResponse;
import com.assistente.inventario.service.ImportacaoPlanilhaService;
import java.io.IOException;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

@RestController
@RequestMapping("/api/inventario/importacao")
@RequiredArgsConstructor
@CrossOrigin(origins = "*")
public class ImportacaoController {

  private static final String XLSX =
      "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet";

  private final ImportacaoPlanilhaService importacaoService;

  // cicloOrigemId opcional (padrão: ciclo anterior ao destino)
  // simular=true valida e devolve o relatório sem gravar nada
  @PostMapping(consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
  public ResponseEntity<ImportacaoResponse> importar(
      @RequestParam("arquivo") MultipartFile arquivo,
      @RequestParam Long cicloId,
      @RequestParam(required = false) Long cicloOrigemId,
      @RequestParam(defaultValue = "false") boolean simular)
      throws IOException {
    return ResponseEntity.ok(importacaoService.importar(arquivo, cicloId, cicloOrigemId, simular));
  }

  @GetMapping("/modelo")
  public ResponseEntity<byte[]> modelo() throws IOException {
    return ResponseEntity.ok()
        .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=modelo_importacao.xlsx")
        .contentType(MediaType.parseMediaType(XLSX))
        .body(importacaoService.gerarModelo());
  }
}
