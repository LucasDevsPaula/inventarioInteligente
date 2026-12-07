package com.assistente.inventario.dto;

public record AtivoCicloResponse(
        Long ativoId,
        String tipoEquipamento,
        String fabricante,
        String modelo,
        String patrimonio,
        String serviceTagSerial,
        String matricula,
        String nomeColaborador,
        String setor,
        boolean temFoto
) {}
