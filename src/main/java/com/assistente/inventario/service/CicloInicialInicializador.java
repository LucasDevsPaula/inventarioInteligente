package com.assistente.inventario.service;

import com.assistente.inventario.model.Ativo;
import com.assistente.inventario.model.CicloInventario;
import com.assistente.inventario.repository.AtivoRepository;
import com.assistente.inventario.repository.CicloInventarioRepository;
import com.assistente.inventario.repository.RegistroInventarioRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Set;

/**
 * Migração: na primeira subida com ciclos, cria o ciclo 1 e atribui a ele os ativos que já
 * existiam. Idempotente: só age se ainda não houver nenhum ciclo.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class CicloInicialInicializador implements ApplicationRunner {

  private final CicloInventarioRepository cicloRepository;
  private final AtivoRepository ativoRepository;
  private final RegistroInventarioRepository registroRepository;

  @Value("${app.ciclo-inicial.nome:Ciclo 1}")
  private String nomeCicloInicial;

  // @Transactional fica em run(), chamado pelo proxy do Spring. Em inicializar(), a chamada
  // interna ignoraria o proxy e os ativos não seriam vinculados ao ciclo.
  @Override
  @Transactional
  public void run(ApplicationArguments args) {
    inicializar();
  }

  void inicializar() {
    if (cicloRepository.count() == 0) {
      List<Ativo> existentes = ativoRepository.findAll();
      if (!existentes.isEmpty()) {
        CicloInventario ciclo =
            cicloRepository.save(CicloInventario.builder().nome(nomeCicloInicial).build());
        existentes.forEach(ativo -> ativo.setCiclo(ciclo));
        log.info("Ciclo inicial '{}' criado com {} ativos.", nomeCicloInicial, existentes.size());
      }
    }
    preencherTemFoto();
  }

  // Roda a cada subida, mas só mexe em ativos ainda sem valor em tem_foto
  void preencherTemFoto() {
    List<Ativo> semValor = ativoRepository.findByTemFotoIsNull();
    if (semValor.isEmpty()) {
      return;
    }
    Set<Long> comFoto = Set.copyOf(registroRepository.findAtivoIdsComRegistro());
    semValor.forEach(ativo -> ativo.setTemFoto(comFoto.contains(ativo.getId())));
    log.info("Flag tem_foto preenchida em {} ativos.", semValor.size());
  }
}
