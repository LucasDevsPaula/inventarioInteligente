package com.assistente.inventario.dto;

public record ColaboradorRequest(
        String matricula,
        String nome,
        String cargo,
        String setor
) {}
