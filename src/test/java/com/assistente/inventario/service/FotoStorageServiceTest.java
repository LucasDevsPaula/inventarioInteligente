package com.assistente.inventario.service;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class FotoStorageServiceTest {

  @TempDir Path dir;

  @Test
  void resolverNomeLivreMantemONomeQuandoNaoExiste() {
    FotoStorageService service = new FotoStorageService(dir.toString());

    assertThat(service.resolverNomeLivre("NOTEBOOK - 1 - SN.jpg", 2L)).isEqualTo("NOTEBOOK - 1 - SN.jpg");
  }

  @Test
  void resolverNomeLivreUsaOCicloQuandoOArquivoJaExiste() throws Exception {
    FotoStorageService service = new FotoStorageService(dir.toString());
    Files.writeString(dir.resolve("NOTEBOOK - 1 - SN.jpg"), "ciclo 1");

    assertThat(service.resolverNomeLivre("NOTEBOOK - 1 - SN.jpg", 2L))
        .isEqualTo("NOTEBOOK - 1 - SN - CICLO 2.jpg");
    assertThat(Files.readString(dir.resolve("NOTEBOOK - 1 - SN.jpg"))).isEqualTo("ciclo 1");
  }

  @Test
  void resolverNomeLivreNumeraQuandoOCicloTambemJaExiste() throws Exception {
    FotoStorageService service = new FotoStorageService(dir.toString());
    Files.writeString(dir.resolve("A.jpg"), "x");
    Files.writeString(dir.resolve("A - CICLO 2.jpg"), "x");

    assertThat(service.resolverNomeLivre("A.jpg", 2L)).isEqualTo("A - CICLO 2 (2).jpg");
  }
}
