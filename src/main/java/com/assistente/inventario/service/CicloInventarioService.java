package com.assistente.inventario.service;

import com.assistente.inventario.dto.AtivoCicloResponse;
import com.assistente.inventario.dto.CicloInventarioResponse;
import com.assistente.inventario.errors.RecursoNaoEncontradoException;
import com.assistente.inventario.model.Ativo;
import com.assistente.inventario.model.CicloInventario;
import com.assistente.inventario.repository.AtivoRepository;
import com.assistente.inventario.repository.CicloInventarioRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.util.List;

@Service
@RequiredArgsConstructor
public class CicloInventarioService {

  private final CicloInventarioRepository cicloRepository;
  private final AtivoRepository ativoRepository;

  // Um ciclo novo nasce vazio: a base dele é preenchida por importação ou pelo fluxo de fotos
  @Transactional
  public CicloInventarioResponse criar(String nome) {
    if (!StringUtils.hasText(nome)) {
      throw new IllegalArgumentException("O nome do ciclo é obrigatório.");
    }
    CicloInventario ciclo =
        cicloRepository.save(CicloInventario.builder().nome(nome.trim()).build());
    return toResponse(ciclo);
  }

  @Transactional(readOnly = true)
  public List<CicloInventarioResponse> listar() {
    return cicloRepository.findAll().stream().map(this::toResponse).toList();
  }

  // temFoto nulo: todos os ativos do ciclo; true/false: só os que combinam
  @Transactional(readOnly = true)
  public List<AtivoCicloResponse> listarAtivos(Long cicloId, Boolean temFoto) {
    buscar(cicloId);
    return ativoRepository.findByCicloId(cicloId).stream()
        .filter(ativo -> temFoto == null || temFoto == Boolean.TRUE.equals(ativo.getTemFoto()))
        .map(this::toAtivoResponse)
        .toList();
  }

  private AtivoCicloResponse toAtivoResponse(Ativo ativo) {
    var colaborador = ativo.getColaborador();
    return new AtivoCicloResponse(
        ativo.getId(),
        ativo.getTipoEquipamento() != null ? ativo.getTipoEquipamento().name() : null,
        ativo.getFabricante(),
        ativo.getModelo(),
        ativo.getPatrimonio(),
        ativo.getServiceTagSerial(),
        colaborador != null ? colaborador.getMatricula() : null,
        colaborador != null ? colaborador.getNome() : null,
        ativo.getSetor() != null ? ativo.getSetor().getNome() : null,
        Boolean.TRUE.equals(ativo.getTemFoto()));
  }

  @Transactional(readOnly = true)
  public CicloInventario buscar(Long id) {
    return cicloRepository
        .findById(id)
        .orElseThrow(() -> new RecursoNaoEncontradoException("Ciclo não encontrado: " + id));
  }

  @Transactional(readOnly = true)
  public CicloInventario buscarAtual() {
    return cicloRepository
        .findTopByOrderByIdDesc()
        .orElseThrow(() -> new RecursoNaoEncontradoException("Nenhum ciclo cadastrado."));
  }

  private CicloInventarioResponse toResponse(CicloInventario ciclo) {
    return new CicloInventarioResponse(
        ciclo.getId(),
        ciclo.getNome(),
        ciclo.getCriadoEm(),
        ativoRepository.countByCicloId(ciclo.getId()));
  }
}
