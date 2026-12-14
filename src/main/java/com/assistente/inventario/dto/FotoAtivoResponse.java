package com.assistente.inventario.dto;

import java.util.List;

/** Resultado do envio de fotos para um ativo já cadastrado. */
public record FotoAtivoResponse(
    Long ativoId,
    boolean temFoto,
    List<String> nomesArquivos,
    List<String> caminhos,
    int totalFotos) {}
