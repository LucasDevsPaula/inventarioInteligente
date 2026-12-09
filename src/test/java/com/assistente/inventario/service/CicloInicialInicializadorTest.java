package com.assistente.inventario.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

import com.assistente.inventario.model.Ativo;
import com.assistente.inventario.model.CicloInventario;
import com.assistente.inventario.repository.AtivoRepository;
import com.assistente.inventario.repository.CicloInventarioRepository;
import com.assistente.inventario.repository.RegistroInventarioRepository;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

@ExtendWith(MockitoExtension.class)
class CicloInicialInicializadorTest {

  @Mock private CicloInventarioRepository cicloRepository;
  @Mock private AtivoRepository ativoRepository;
  @Mock private RegistroInventarioRepository registroRepository;
  @InjectMocks private CicloInicialInicializador inicializador;

  @Test
  void criaCicloUmELigaOsAtivosExistentes() {
    ReflectionTestUtils.setField(inicializador, "nomeCicloInicial", "Ciclo 1");
    Ativo a1 = Ativo.builder().id(1L).build();
    Ativo a2 = Ativo.builder().id(2L).build();
    when(cicloRepository.count()).thenReturn(0L);
    when(ativoRepository.findAll()).thenReturn(List.of(a1, a2));
    when(cicloRepository.save(any(CicloInventario.class))).thenAnswer(inv -> inv.getArgument(0));

    inicializador.inicializar();

    ArgumentCaptor<CicloInventario> captor = ArgumentCaptor.forClass(CicloInventario.class);
    verify(cicloRepository).save(captor.capture());
    assertThat(captor.getValue().getNome()).isEqualTo("Ciclo 1");
    assertThat(a1.getCiclo()).isSameAs(captor.getValue());
    assertThat(a2.getCiclo()).isSameAs(captor.getValue());
  }

  @Test
  void naoCriaNadaQuandoJaExisteCiclo() {
    when(cicloRepository.count()).thenReturn(2L);

    inicializador.inicializar();

    verify(cicloRepository, never()).save(any());
    verify(ativoRepository, never()).findAll();
  }

  @Test
  void naoCriaCicloQuandoNaoHaAtivos() {
    when(cicloRepository.count()).thenReturn(0L);
    when(ativoRepository.findAll()).thenReturn(List.of());

    inicializador.inicializar();

    verify(cicloRepository, never()).save(any());
  }

  @Test
  void preencheTemFotoPelosRegistrosExistentes() {
    Ativo comFoto = Ativo.builder().id(1L).build();
    Ativo semFoto = Ativo.builder().id(2L).build();
    when(cicloRepository.count()).thenReturn(1L);
    when(ativoRepository.findByTemFotoIsNull()).thenReturn(List.of(comFoto, semFoto));
    when(registroRepository.findAtivoIdsComRegistro()).thenReturn(List.of(1L));

    inicializador.inicializar();

    assertThat(comFoto.getTemFoto()).isTrue();
    assertThat(semFoto.getTemFoto()).isFalse();
  }

  @Test
  void backfillNaoAlteraAtivosQueJaTemValor() {
    when(cicloRepository.count()).thenReturn(1L);
    when(ativoRepository.findByTemFotoIsNull()).thenReturn(List.of());

    inicializador.inicializar();

    verify(registroRepository, never()).findAtivoIdsComRegistro();
  }
}
