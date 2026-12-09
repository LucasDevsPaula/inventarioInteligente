package com.assistente.inventario.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

import com.assistente.inventario.dto.ColaboradorRequest;
import com.assistente.inventario.dto.ColaboradorResponse;
import com.assistente.inventario.errors.ConflitoException;
import com.assistente.inventario.errors.RecursoNaoEncontradoException;
import com.assistente.inventario.model.Colaborador;
import com.assistente.inventario.repository.AtivoRepository;
import com.assistente.inventario.repository.ColaboradorRepository;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class ColaboradorServiceTest {

  @Mock private ColaboradorRepository colaboradorRepository;
  @Mock private AtivoRepository ativoRepository;
  @InjectMocks private ColaboradorService service;

  private Colaborador existente;

  @BeforeEach
  void setUp() {
    existente =
        Colaborador.builder()
            .id(1L)
            .matricula("123")
            .nome("Maria Silva")
            .cargo("Analista")
            .setor("TI")
            .build();
  }

  @Test
  void criarRejeitaMatriculaDuplicada() {
    when(colaboradorRepository.existsByMatricula("123")).thenReturn(true);

    assertThatThrownBy(() -> service.criar(new ColaboradorRequest("123", "Outro", "Cargo", null)))
        .isInstanceOf(ConflitoException.class);
    verify(colaboradorRepository, never()).save(any());
  }

  @Test
  void criarRejeitaNomeDuplicado() {
    when(colaboradorRepository.existsByMatricula("999")).thenReturn(false);
    when(colaboradorRepository.findByNomeIgnoreCase("Maria Silva"))
        .thenReturn(Optional.of(existente));

    assertThatThrownBy(
            () -> service.criar(new ColaboradorRequest("999", "Maria Silva", "Cargo", null)))
        .isInstanceOf(ConflitoException.class);
  }

  @Test
  void criarPersisteColaboradorComDadosNormalizados() {
    when(colaboradorRepository.existsByMatricula("999")).thenReturn(false);
    when(colaboradorRepository.findByNomeIgnoreCase("João")).thenReturn(Optional.empty());
    when(colaboradorRepository.save(any(Colaborador.class)))
        .thenAnswer(
            inv -> {
              Colaborador c = inv.getArgument(0);
              c.setId(2L);
              return c;
            });

    ColaboradorResponse resp =
        service.criar(new ColaboradorRequest(" 999 ", " João ", "Técnico", "  "));

    assertThat(resp.matricula()).isEqualTo("999");
    assertThat(resp.nome()).isEqualTo("João");
    assertThat(resp.setor()).isNull();
  }

  @Test
  void buscarPorMatriculaRetorna404QuandoNaoExiste() {
    when(colaboradorRepository.findByMatricula("000")).thenReturn(Optional.empty());

    assertThatThrownBy(() -> service.buscarPorMatricula("000"))
        .isInstanceOf(RecursoNaoEncontradoException.class);
  }

  @Test
  void atualizarMantemMatriculaEVerificaNomeDeOutroColaborador() {
    Colaborador outro = Colaborador.builder().id(9L).matricula("777").nome("Ana").build();
    when(colaboradorRepository.findByMatricula("123")).thenReturn(Optional.of(existente));
    when(colaboradorRepository.findByNomeIgnoreCase("Ana")).thenReturn(Optional.of(outro));

    assertThatThrownBy(
            () -> service.atualizar("123", new ColaboradorRequest("999", "Ana", "Cargo", "TI")))
        .isInstanceOf(ConflitoException.class);
    verify(colaboradorRepository, never()).save(any());
  }

  @Test
  void atualizarIgnoraMatriculaDoCorpo() {
    when(colaboradorRepository.findByMatricula("123")).thenReturn(Optional.of(existente));
    when(colaboradorRepository.findByNomeIgnoreCase("Maria Nova")).thenReturn(Optional.empty());
    when(colaboradorRepository.save(any(Colaborador.class))).thenAnswer(inv -> inv.getArgument(0));

    ColaboradorResponse resp =
        service.atualizar("123", new ColaboradorRequest("999", "Maria Nova", "Gerente", "Financeiro"));

    assertThat(resp.matricula()).isEqualTo("123");
    assertThat(resp.nome()).isEqualTo("Maria Nova");
    assertThat(resp.setor()).isEqualTo("Financeiro");
  }

  @Test
  void excluirBloqueiaColaboradorComAtivos() {
    when(colaboradorRepository.findByMatricula("123")).thenReturn(Optional.of(existente));
    when(ativoRepository.existsByColaboradorId(1L)).thenReturn(true);

    assertThatThrownBy(() -> service.excluir("123")).isInstanceOf(ConflitoException.class);
    verify(colaboradorRepository, never()).delete(any());
  }

  @Test
  void excluirRemoveColaboradorSemAtivos() {
    when(colaboradorRepository.findByMatricula("123")).thenReturn(Optional.of(existente));
    when(ativoRepository.existsByColaboradorId(1L)).thenReturn(false);

    service.excluir("123");

    verify(colaboradorRepository).delete(existente);
  }
}
