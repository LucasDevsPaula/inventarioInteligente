package com.assistente.inventario.dto;

import java.util.List;
import java.util.Map;

/**
 * Relatório da importação. {@code pendencias} traz só as linhas que pedem atenção (tudo menos
 * INALTERADO); {@code dadosAjustados} conta linhas com outras colunas atualizadas sem exigir foto ({@code ajustesPorCampo} por coluna); {@code diferencasPorCampo} diz quantas linhas mudaram em cada coluna; {@code precisamFoto} conta as que ficaram com tem_foto=false.
 */
public record ImportacaoResponse(
    boolean simulacao,
    Long cicloId,
    Long cicloOrigemId,
    String cicloOrigemNome,
    String aviso,
    int total,
    int criados,
    int atualizados,
    int semFotoAnterior,
    int inalterados,
    int precisamFoto,
    int erros,
    int dadosAjustados,
    Map<String, Integer> ajustesPorCampo,
    Map<String, Integer> diferencasPorCampo,
    List<LinhaImportacao> pendencias,
    List<AusenteImportacao> naoEncontradosNaPlanilha) {}
