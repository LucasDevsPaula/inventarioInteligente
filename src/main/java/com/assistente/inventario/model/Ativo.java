package com.assistente.inventario.model;

import com.assistente.inventario.model.enums.TipoEquipamento;
import jakarta.persistence.*;
import lombok.*;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

@Entity
@Table(name = "ativos")
@Getter
@Setter
@AllArgsConstructor
@NoArgsConstructor
@Builder
public class Ativo {
  @Id
  @GeneratedValue(strategy = GenerationType.IDENTITY)
  private Long id;

  @ManyToOne(fetch = FetchType.LAZY)
  @JoinColumn(name = "colaborador_id")
  private Colaborador colaborador;

  @ManyToOne(fetch = FetchType.LAZY)
  @JoinColumn(name = "setor_id")
  private Setor setor;

  // Nulo só durante a migração do ciclo 1 (ver CicloInicialInicializador)
  @ManyToOne(fetch = FetchType.LAZY)
  @JoinColumn(name = "ciclo_id")
  private CicloInventario ciclo;

  @Enumerated(EnumType.STRING)
  @Column(name = "tipo_equipamento", nullable = false, length = 50)
  private TipoEquipamento tipoEquipamento;

  @Column(length = 100)
  private String fabricante;

  @Column(length = 150)
  private String modelo;

  @Column(length = 50)
  private String patrimonio;

  @Column(name = "service_tag_serial", length = 100)
  private String serviceTagSerial;

  @Column(name = "numero_serie", length = 100)
  private String numeroSerie;

  @Column(name = "imei_1", length = 20)
  private String imei1;

  @Column(name = "mac_address", length = 50)
  private String macAddress;

  @Column(name = "linha_corporativa", length = 30)
  private String linhaCorporativa;

  @Column(length = 100)
  private String processador;

  @Column(length = 30)
  private String status;

  @Column(name = "nota_fiscal", length = 50)
  private String notaFiscal;

  @Column(name = "nota_fiscal_se", length = 50)
  private String notaFiscalSe;

  private LocalDate recebido;

  @Column(length = 500)
  private String observacao;

  @Column(name = "data_atualizacao")
  private LocalDateTime dataAtualizacao;

  // Boolean (não primitivo) para o ddl-auto:update aceitar as linhas antigas; o runner preenche
  @Column(name = "tem_foto")
  private Boolean temFoto;

  // Como o ativo entrou pela importação: ALTERADO ou NOVO (nulo = sem destaque na exportação)
  @Column(name = "origem_importacao", length = 20)
  private String origemImportacao;

  // Colunas que mudaram na importação (ALTERADO), separadas por vírgula: MATRICULA,SETOR,STATUS
  @Column(name = "campos_alterados_importacao", length = 100)
  private String camposAlteradosImportacao;

  @OneToMany(mappedBy = "ativo", cascade = CascadeType.ALL, orphanRemoval = true)
  private List<RegistroInventario> fotos;

  @PrePersist
  @PreUpdate
  public void preUpdate() {
    this.dataAtualizacao = LocalDateTime.now();
    if (this.status == null) {
      this.status = "EM_USO";
    }
  }
}
