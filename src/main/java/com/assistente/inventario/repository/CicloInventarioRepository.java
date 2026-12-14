package com.assistente.inventario.repository;

import com.assistente.inventario.model.CicloInventario;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.Optional;

@Repository
public interface CicloInventarioRepository extends JpaRepository<CicloInventario, Long> {
  // "Mais recente" = último criado (maior id)
  Optional<CicloInventario> findTopByOrderByIdDesc();

  // Ciclo imediatamente anterior ao de id informado
  Optional<CicloInventario> findTopByIdLessThanOrderByIdDesc(Long id);
}
