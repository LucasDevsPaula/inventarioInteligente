package com.assistente.inventario.controller;

import com.assistente.inventario.dto.AtivoCicloResponse;
import com.assistente.inventario.dto.CicloInventarioResponse;
import com.assistente.inventario.dto.CriarCicloRequest;
import com.assistente.inventario.model.CicloInventario;
import com.assistente.inventario.service.CicloInventarioService;
import com.assistente.inventario.service.InventarioService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.io.IOException;
import java.util.List;

@RestController
@RequestMapping("/api/inventario/ciclos")
@RequiredArgsConstructor
@CrossOrigin(origins = "*")
public class CicloInventarioController {

  private static final String XLSX =
      "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet";

  private final CicloInventarioService cicloService;
  private final InventarioService inventarioService;

  @PostMapping
  public ResponseEntity<CicloInventarioResponse> criar(@RequestBody CriarCicloRequest request) {
    return ResponseEntity.status(HttpStatus.CREATED).body(cicloService.criar(request.nome()));
  }

  @GetMapping
  public ResponseEntity<List<CicloInventarioResponse>> listar() {
    return ResponseEntity.ok(cicloService.listar());
  }

  // Ex.: GET /api/inventario/ciclos/1/ativos?temFoto=false  (ativos sem foto no ciclo 1)
  @GetMapping("/{id}/ativos")
  public ResponseEntity<List<AtivoCicloResponse>> listarAtivos(
      @PathVariable Long id, @RequestParam(required = false) Boolean temFoto) {
    return ResponseEntity.ok(cicloService.listarAtivos(id, temFoto));
  }

  @GetMapping("/{id}/exportar-excel")
  public ResponseEntity<byte[]> exportarExcel(@PathVariable Long id) throws IOException {
    CicloInventario ciclo = cicloService.buscar(id);
    return excel(inventarioService.exportarExcel(ciclo.getId()), ciclo.getId());
  }

  private static ResponseEntity<byte[]> excel(byte[] conteudo, Long cicloId) {
    return ResponseEntity.ok()
        .header(
            HttpHeaders.CONTENT_DISPOSITION,
            "attachment; filename=inventario_ciclo_" + cicloId + ".xlsx")
        .contentType(MediaType.parseMediaType(XLSX))
        .body(conteudo);
  }
}
