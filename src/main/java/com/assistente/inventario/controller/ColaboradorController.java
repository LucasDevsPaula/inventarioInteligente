package com.assistente.inventario.controller;

import com.assistente.inventario.dto.ColaboradorRequest;
import com.assistente.inventario.dto.ColaboradorResponse;
import com.assistente.inventario.service.ColaboradorService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/colaboradores")
@RequiredArgsConstructor
@CrossOrigin(origins = "*")
public class ColaboradorController {

  private final ColaboradorService colaboradorService;

  @PostMapping
  public ResponseEntity<ColaboradorResponse> criar(@RequestBody ColaboradorRequest request) {
    return ResponseEntity.status(HttpStatus.CREATED).body(colaboradorService.criar(request));
  }

  @GetMapping
  public ResponseEntity<List<ColaboradorResponse>> listar(
      @RequestParam(required = false) String nome,
      @RequestParam(required = false) String setor) {
    return ResponseEntity.ok(colaboradorService.listar(nome, setor));
  }

  @GetMapping("/{matricula}")
  public ResponseEntity<ColaboradorResponse> buscarPorMatricula(@PathVariable String matricula) {
    return ResponseEntity.ok(colaboradorService.buscarPorMatricula(matricula));
  }

  @PutMapping("/{matricula}")
  public ResponseEntity<ColaboradorResponse> atualizar(
      @PathVariable String matricula, @RequestBody ColaboradorRequest request) {
    return ResponseEntity.ok(colaboradorService.atualizar(matricula, request));
  }

  @DeleteMapping("/{matricula}")
  public ResponseEntity<Void> excluir(@PathVariable String matricula) {
    colaboradorService.excluir(matricula);
    return ResponseEntity.noContent().build();
  }
}
