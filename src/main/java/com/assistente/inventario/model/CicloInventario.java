package com.assistente.inventario.model;

import jakarta.persistence.*;
import lombok.*;

import java.time.LocalDateTime;

// Cada ciclo tem a sua própria base de ativos (ativos.ciclo_id).
@Entity
@Table(name = "ciclos_inventario")
@Getter
@Setter
@AllArgsConstructor
@NoArgsConstructor
@Builder
public class CicloInventario {
  @Id
  @GeneratedValue(strategy = GenerationType.IDENTITY)
  private Long id;

  @Column(nullable = false, length = 100)
  private String nome;

  @Column(name = "criado_em")
  private LocalDateTime criadoEm;

  @PrePersist
  public void prePersist() {
    this.criadoEm = LocalDateTime.now();
  }
}
