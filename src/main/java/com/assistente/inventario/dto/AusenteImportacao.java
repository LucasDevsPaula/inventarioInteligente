package com.assistente.inventario.dto;

/** Ativo do ciclo anterior que não apareceu na planilha (não é copiado para o ciclo novo). */
public record AusenteImportacao(
    Long ativoId, String tipoEquipamento, String patrimonio, String serviceTagSerial) {}
