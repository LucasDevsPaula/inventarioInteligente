package com.assistente.inventario.dto;

import java.util.List;

/**
 * Resultado de uma linha da planilha. status: CRIADO, ATUALIZADO, INALTERADO, SEM_FOTO_ANTERIOR ou
 * ERRO. precisaFoto indica que o ativo ficou com tem_foto=false no ciclo novo.
 *
 * <p>camposAlterados: mudanças que exigem nova foto (matrícula e setor). ajustes: demais
 * colunas que diferiram e foram atualizadas no ciclo novo, sem exigir foto.
 */
public record LinhaImportacao(
    int linha,
    String status,
    String mensagem,
    Long ativoId,
    boolean precisaFoto,
    List<String> camposAlterados,
    List<String> ajustes) {

  public LinhaImportacao(
      int linha,
      String status,
      String mensagem,
      Long ativoId,
      boolean precisaFoto,
      List<String> camposAlterados) {
    this(linha, status, mensagem, ativoId, precisaFoto, camposAlterados, List.of());
  }
}
