package com.assistente.inventario.dto;

import java.time.LocalDateTime;

public record CicloInventarioResponse(
        Long id,
        String nome,
        LocalDateTime criadoEm,
        long totalAtivos
) {}
