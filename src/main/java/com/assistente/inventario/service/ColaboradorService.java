package com.assistente.inventario.service;

import com.assistente.inventario.dto.ColaboradorRequest;
import com.assistente.inventario.dto.ColaboradorResponse;
import com.assistente.inventario.errors.ConflitoException;
import com.assistente.inventario.errors.RecursoNaoEncontradoException;
import com.assistente.inventario.model.Colaborador;
import com.assistente.inventario.repository.AtivoRepository;
import com.assistente.inventario.repository.ColaboradorRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.util.List;
import java.util.Objects;

@Service
@RequiredArgsConstructor
public class ColaboradorService {

  private final ColaboradorRepository colaboradorRepository;
  private final AtivoRepository ativoRepository;

  @Transactional
  public ColaboradorResponse criar(ColaboradorRequest request) {
    String matricula = obrigatorio(request.matricula(), "A matrícula é obrigatória.");
    String nome = obrigatorio(request.nome(), "O nome é obrigatório.");
    String cargo = obrigatorio(request.cargo(), "O cargo é obrigatório.");

    if (colaboradorRepository.existsByMatricula(matricula)) {
      throw new ConflitoException("Já existe colaborador com a matrícula " + matricula + ".");
    }
    verificarNomeDisponivel(nome, null);

    Colaborador colaborador =
        colaboradorRepository.save(
            Colaborador.builder()
                .matricula(matricula)
                .nome(nome)
                .cargo(cargo)
                .setor(normalizarOpcional(request.setor()))
                .build());
    return toResponse(colaborador);
  }

  @Transactional(readOnly = true)
  public List<ColaboradorResponse> listar(String nome, String setor) {
    List<Colaborador> base =
        StringUtils.hasText(nome)
            ? colaboradorRepository.findByNomeContainingIgnoreCase(nome.trim())
            : colaboradorRepository.findAll();

    return base.stream()
        .filter(c -> !StringUtils.hasText(setor) || setor.trim().equalsIgnoreCase(c.getSetor()))
        .map(this::toResponse)
        .toList();
  }

  @Transactional(readOnly = true)
  public ColaboradorResponse buscarPorMatricula(String matricula) {
    return toResponse(buscarEntidade(matricula));
  }

  @Transactional
  public ColaboradorResponse atualizar(String matricula, ColaboradorRequest request) {
    // A matrícula vem da URL e é imutável: o valor eventualmente enviado no corpo é ignorado.
    Colaborador colaborador = buscarEntidade(matricula);
    String nome = obrigatorio(request.nome(), "O nome é obrigatório.");
    String cargo = obrigatorio(request.cargo(), "O cargo é obrigatório.");

    verificarNomeDisponivel(nome, colaborador.getId());
    colaborador.setNome(nome);
    colaborador.setCargo(cargo);
    colaborador.setSetor(normalizarOpcional(request.setor()));

    return toResponse(colaboradorRepository.save(colaborador));
  }

  @Transactional
  public void excluir(String matricula) {
    Colaborador colaborador = buscarEntidade(matricula);
    if (ativoRepository.existsByColaboradorId(colaborador.getId())) {
      throw new ConflitoException(
          "O colaborador possui ativos vinculados. Reatribua ou remova os ativos antes de excluí-lo.");
    }
    colaboradorRepository.delete(colaborador);
  }

  private Colaborador buscarEntidade(String matricula) {
    String matriculaNormalizada = obrigatorio(matricula, "A matrícula é obrigatória.");
    return colaboradorRepository
        .findByMatricula(matriculaNormalizada)
        .orElseThrow(
            () ->
                new RecursoNaoEncontradoException(
                    "Colaborador não encontrado para a matrícula " + matriculaNormalizada + "."));
  }

  private void verificarNomeDisponivel(String nome, Long idAtual) {
    boolean emUso =
        colaboradorRepository
            .findByNomeIgnoreCase(nome)
            .filter(outro -> !Objects.equals(outro.getId(), idAtual))
            .isPresent();
    if (emUso) {
      throw new ConflitoException("Já existe colaborador com o nome " + nome + ".");
    }
  }

  private static String obrigatorio(String valor, String mensagem) {
    if (!StringUtils.hasText(valor)) {
      throw new IllegalArgumentException(mensagem);
    }
    return valor.trim();
  }

  private static String normalizarOpcional(String valor) {
    return StringUtils.hasText(valor) ? valor.trim() : null;
  }

  private ColaboradorResponse toResponse(Colaborador c) {
    return new ColaboradorResponse(
        c.getId(),
        c.getMatricula(),
        c.getNome(),
        c.getCargo(),
        c.getSetor(),
        c.getDataCadastro());
  }
}
