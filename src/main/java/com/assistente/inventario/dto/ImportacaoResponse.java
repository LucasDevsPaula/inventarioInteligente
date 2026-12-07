package com.assistente.inventario.dto;

import java.util.List;

public record ImportacaoResponse(
        boolean simulacao,
        Long cicloId,
        int total,
        int criados,
        int jaExistem,
        int erros,
        List<LinhaImportacao> linhas
) {}
