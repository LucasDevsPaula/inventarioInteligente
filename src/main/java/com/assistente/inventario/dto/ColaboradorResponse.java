package com.assistente.inventario.dto;

import java.time.LocalDateTime;

public record ColaboradorResponse(
        Long id,
        String matricula,
        String nome,
        String cargo,
        String setor,
        LocalDateTime dataCadastro
) {}
