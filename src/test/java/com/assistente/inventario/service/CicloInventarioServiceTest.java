package com.assistente.inventario.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

import com.assistente.inventario.dto.CicloInventarioResponse;
import com.assistente.inventario.errors.RecursoNaoEncontradoException;
import com.assistente.inventario.model.CicloInventario;
import com.assistente.inventario.repository.AtivoRepository;
import com.assistente.inventario.repository.CicloInventarioRepository;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class CicloInventarioServiceTest {

  @Mock private CicloInventarioRepository cicloRepository;
  @Mock private AtivoRepository ativoRepository;
  @InjectMocks private CicloInventarioService service;

  @Test
  void criarRecusaNomeVazio() {
    assertThatThrownBy(() -> service.criar("  "))
        .isInstanceOf(IllegalArgumentException.class);
    verify(cicloRepository, never()).save(any());
  }

  @Test
  void criarSalvaCicloComNomeNormalizadoENasceVazio() {
    when(cicloRepository.save(any(CicloInventario.class)))
        .thenAnswer(
            inv -> {
              CicloInventario c = inv.getArgument(0);
              c.setId(2L);
              return c;
            });
    when(ativoRepository.countByCicloId(2L)).thenReturn(0L);

    CicloInventarioResponse resp = service.criar("  Ciclo 2 ");

    assertThat(resp.id()).isEqualTo(2L);
    assertThat(resp.nome()).isEqualTo("Ciclo 2");
    assertThat(resp.totalAtivos()).isZero();
  }

  @Test
  void listarInformaTotalDeAtivosDeCadaCiclo() {
    CicloInventario c1 = CicloInventario.builder().id(1L).nome("Ciclo 1").build();
    when(cicloRepository.findAll()).thenReturn(List.of(c1));
    when(ativoRepository.countByCicloId(1L)).thenReturn(612L);

    assertThat(service.listar()).singleElement().satisfies(r -> {
      assertThat(r.nome()).isEqualTo("Ciclo 1");
      assertThat(r.totalAtivos()).isEqualTo(612L);
    });
  }

  @Test
  void buscarRetorna404ParaCicloInexistente() {
    when(cicloRepository.findById(99L)).thenReturn(Optional.empty());

    assertThatThrownBy(() -> service.buscar(99L))
        .isInstanceOf(RecursoNaoEncontradoException.class);
  }

  @Test
  void buscarAtualUsaOCicloMaisRecente() {
    CicloInventario ultimo = CicloInventario.builder().id(3L).nome("Ciclo 3").build();
    when(cicloRepository.findTopByOrderByIdDesc()).thenReturn(Optional.of(ultimo));

    assertThat(service.buscarAtual()).isSameAs(ultimo);
  }

  @Test
  void buscarAtualSemCiclosRetorna404() {
    when(cicloRepository.findTopByOrderByIdDesc()).thenReturn(Optional.empty());

    assertThatThrownBy(() -> service.buscarAtual())
        .isInstanceOf(RecursoNaoEncontradoException.class);
  }
}
