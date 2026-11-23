package com.assistente.inventario.model;

import jakarta.persistence.*;
import lombok.*;

@Entity
@Table(name = "setores")
@Getter
@Setter
@AllArgsConstructor
@NoArgsConstructor
@Builder
public class Setor {
  @Id
  @GeneratedValue(strategy = GenerationType.IDENTITY)
  private Long id;

  @Column(nullable = false, unique = true, length = 100)
  private String nome;
}
