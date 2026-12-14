package com.assistente.inventario.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.assistente.inventario.dto.ImportacaoResponse;
import com.assistente.inventario.dto.LinhaImportacao;
import com.assistente.inventario.errors.ConflitoException;
import com.assistente.inventario.model.Ativo;
import com.assistente.inventario.model.CicloInventario;
import com.assistente.inventario.model.Colaborador;
import com.assistente.inventario.model.RegistroInventario;
import com.assistente.inventario.model.Setor;
import com.assistente.inventario.model.enums.TipoEquipamento;
import com.assistente.inventario.repository.AtivoRepository;
import com.assistente.inventario.repository.CicloInventarioRepository;
import com.assistente.inventario.repository.ColaboradorRepository;
import com.assistente.inventario.repository.RegistroInventarioRepository;
import com.assistente.inventario.repository.SetorRepository;
import java.io.ByteArrayOutputStream;
import java.util.List;
import java.util.Optional;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.mock.web.MockMultipartFile;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class ImportacaoPlanilhaServiceTest {

  private static final String[] CAB = {
    "MATRÍCULA", "NOME", "SETOR", "EQUIPAMENTO", "SERVICE TAG / S/N", "PATRIMÔNIO", "STATUS",
    "NÚMERO DE SÉRIE", "FABRICANTE", "NOTA FISCAL", "NOTA FISCAL SE", "RECEBIDO", "OBSERVAÇÃO"
  };

  @Mock private CicloInventarioRepository cicloRepository;
  @Mock private AtivoRepository ativoRepository;
  @Mock private ColaboradorRepository colaboradorRepository;
  @Mock private SetorRepository setorRepository;
  @Mock private RegistroInventarioRepository registroRepository;
  @InjectMocks private ImportacaoPlanilhaService service;

  private CicloInventario origem;
  private CicloInventario destino;
  private Colaborador ana;
  private Colaborador bia;
  private Setor ti;

  @BeforeEach
  void preparar() {
    origem = CicloInventario.builder().id(1L).nome("Ciclo 1").build();
    destino = CicloInventario.builder().id(2L).nome("Ciclo 2").build();
    ana = Colaborador.builder().id(1L).matricula("100").nome("Ana").cargo("Analista").build();
    bia = Colaborador.builder().id(2L).matricula("200").nome("Bia").cargo("Analista").build();
    ti = Setor.builder().id(1L).nome("TI").build();
    when(cicloRepository.findById(2L)).thenReturn(Optional.of(destino));
    when(cicloRepository.findTopByIdLessThanOrderByIdDesc(2L)).thenReturn(Optional.of(origem));
    when(ativoRepository.findByCicloId(2L)).thenReturn(List.of());
    when(colaboradorRepository.findByMatricula("100")).thenReturn(Optional.of(ana));
    when(colaboradorRepository.findByMatricula("200")).thenReturn(Optional.of(bia));
    when(setorRepository.findByNomeIgnoreCase("TI")).thenReturn(Optional.of(ti));
    when(ativoRepository.save(any(Ativo.class)))
        .thenAnswer(
            inv -> {
              Ativo a = inv.getArgument(0);
              if (a.getId() == null) a.setId(900L);
              return a;
            });
  }

  private Ativo ativoOrigem(long id, String patrimonio, String serial, Boolean temFoto) {
    return Ativo.builder()
        .id(id)
        .ciclo(origem)
        .colaborador(ana)
        .setor(ti)
        .tipoEquipamento(TipoEquipamento.NOTEBOOK)
        .patrimonio(patrimonio)
        .serviceTagSerial(serial)
        .status("EM_USO")
        .temFoto(temFoto)
        .build();
  }

  private MockMultipartFile planilha(String[]... linhas) throws Exception {
    try (XSSFWorkbook wb = new XSSFWorkbook();
        ByteArrayOutputStream out = new ByteArrayOutputStream()) {
      Sheet sheet = wb.createSheet("Inventário");
      Row h = sheet.createRow(0);
      for (int i = 0; i < CAB.length; i++) h.createCell(i).setCellValue(CAB[i]);
      for (int r = 0; r < linhas.length; r++) {
        Row row = sheet.createRow(r + 1);
        for (int c = 0; c < linhas[r].length; c++) row.createCell(c).setCellValue(linhas[r][c]);
      }
      wb.write(out);
      return new MockMultipartFile("arquivo", "inv.xlsx", "application/octet-stream", out.toByteArray());
    }
  }

  private String origemSalva() {
    org.mockito.ArgumentCaptor<Ativo> captor = org.mockito.ArgumentCaptor.forClass(Ativo.class);
    verify(ativoRepository).save(captor.capture());
    return captor.getValue().getOrigemImportacao();
  }

  private static String[] linha(String... v) {
    return v;
  }

  @Test
  void itemIgualComFotoCopiaComFotoEOsRegistros() throws Exception {
    Ativo a = ativoOrigem(10L, "000123", "SN1", true);
    when(ativoRepository.findByCicloId(1L)).thenReturn(List.of(a));
    when(registroRepository.findByAtivoIdOrderByCriadoEmDesc(10L))
        .thenReturn(
            List.of(RegistroInventario.builder().id(5L).caminhoFoto("/f/a.jpg").build()));

    ImportacaoResponse r =
        service.importar(
            planilha(linha("100", "Ana", "TI", "NOTEBOOK", "SN1", "123", "EM USO")), 2L, null, false);

    assertThat(r.inalterados()).isEqualTo(1);
    assertThat(r.precisamFoto()).isZero();
    assertThat(origemSalva()).isNull();
    verify(registroRepository).saveAll(any());
    assertThat(r.cicloOrigemId()).isEqualTo(1L);
  }

  @Test
  void itemAlteradoPerdeFotoEListaCampos() throws Exception {
    when(ativoRepository.findByCicloId(1L)).thenReturn(List.of(ativoOrigem(10L, "000123", "SN1", true)));

    ImportacaoResponse r =
        service.importar(
            planilha(linha("200", "Bia", "TI", "NOTEBOOK", "SN1", "123", "")), 2L, null, false);

    LinhaImportacao l = r.pendencias().get(0);
    assertThat(l.status()).isEqualTo("ATUALIZADO");
    assertThat(l.precisaFoto()).isTrue();
    assertThat(l.camposAlterados()).containsExactly("MATRÍCULA: '100' → '200'");
    assertThat(r.pendencias()).hasSize(1);
    assertThat(origemSalva()).isEqualTo("ALTERADO");
    org.mockito.ArgumentCaptor<Ativo> cap = org.mockito.ArgumentCaptor.forClass(Ativo.class);
    verify(ativoRepository).save(cap.capture());
    assertThat(cap.getValue().getCamposAlteradosImportacao()).isEqualTo("MATRÍCULA");
    verify(registroRepository, never()).saveAll(any());
  }

  @Test
  void itemSemFotoNoCicloAnteriorContinuaSemFoto() throws Exception {
    when(ativoRepository.findByCicloId(1L)).thenReturn(List.of(ativoOrigem(10L, "000123", "SN1", null)));

    ImportacaoResponse r =
        service.importar(
            planilha(linha("100", "Ana", "TI", "NOTEBOOK", "SN1", "", "")), 2L, null, false);

    assertThat(r.pendencias().get(0).status()).isEqualTo("SEM_FOTO_ANTERIOR");
    assertThat(r.precisamFoto()).isEqualTo(1);
  }

  @Test
  void itemNovoEntraSemFotoEAusenteEhListado() throws Exception {
    when(ativoRepository.findByCicloId(1L)).thenReturn(List.of(ativoOrigem(10L, "000123", "SN1", true)));

    ImportacaoResponse r =
        service.importar(
            planilha(linha("100", "Ana", "TI", "MONITOR", "SN9", "999", "")), 2L, null, false);

    assertThat(r.criados()).isEqualTo(1);
    assertThat(origemSalva()).isEqualTo("NOVO");
    assertThat(r.pendencias().get(0).precisaFoto()).isTrue();
    assertThat(r.naoEncontradosNaPlanilha()).hasSize(1);
    assertThat(r.naoEncontradosNaPlanilha().get(0).ativoId()).isEqualTo(10L);
  }

  @Test
  void colaboradorInexistenteGeraErroDeLinha() throws Exception {
    when(colaboradorRepository.findByMatricula("999")).thenReturn(Optional.empty());

    ImportacaoResponse r =
        service.importar(
            planilha(linha("999", "", "TI", "MONITOR", "SN9", "", "")), 2L, null, false);

    assertThat(r.erros()).isEqualTo(1);
    assertThat(r.pendencias().get(0).mensagem()).contains("não cadastrado");
  }

  @Test
  void correspondenciaAmbiguaGeraErro() throws Exception {
    when(ativoRepository.findByCicloId(1L))
        .thenReturn(
            List.of(ativoOrigem(10L, "000123", "SN1", true), ativoOrigem(11L, "000456", "SN2", true)));

    ImportacaoResponse r =
        service.importar(
            planilha(linha("100", "Ana", "TI", "NOTEBOOK", "SN2", "123", "")), 2L, null, false);

    assertThat(r.erros()).isEqualTo(1);
    assertThat(r.pendencias().get(0).mensagem()).contains("Mais de um ativo");
  }

  @Test
  void linhaRepetidaNaPlanilhaGeraErro() throws Exception {
    when(ativoRepository.findByCicloId(1L)).thenReturn(List.of(ativoOrigem(10L, "000123", "SN1", true)));

    ImportacaoResponse r =
        service.importar(
            planilha(
                linha("100", "Ana", "TI", "NOTEBOOK", "SN1", "", ""),
                linha("100", "Ana", "TI", "NOTEBOOK", "SN1", "", "")),
            2L,
            null,
            false);

    assertThat(r.inalterados()).isEqualTo(1);
    assertThat(r.erros()).isEqualTo(1);
  }

  @Test
  void simularNaoGravaNada() throws Exception {
    when(ativoRepository.findByCicloId(1L)).thenReturn(List.of(ativoOrigem(10L, "000123", "SN1", true)));

    ImportacaoResponse r =
        service.importar(
            planilha(
                linha("100", "Ana", "TI", "NOTEBOOK", "SN1", "", ""),
                linha("100", "Ana", "TI", "MONITOR", "SN9", "", "")),
            2L,
            null,
            true);

    assertThat(r.simulacao()).isTrue();
    assertThat(r.total()).isEqualTo(2);
    verify(ativoRepository, never()).save(any());
    verify(registroRepository, never()).saveAll(any());
  }

  @Test
  void cicloDestinoComAtivosRetornaConflito() {
    when(ativoRepository.findByCicloId(2L)).thenReturn(List.of(ativoOrigem(50L, "1", "X", false)));

    assertThatThrownBy(() -> service.importar(planilha(), 2L, null, false))
        .isInstanceOf(ConflitoException.class);
  }

  @Test
  void cicloOrigemExplicitoSubstituiOAnterior() throws Exception {
    CicloInventario c1 = CicloInventario.builder().id(7L).nome("Ciclo 7").build();
    when(cicloRepository.findById(7L)).thenReturn(Optional.of(c1));
    Ativo a = ativoOrigem(10L, "000123", "SN1", true);
    when(ativoRepository.findByCicloId(7L)).thenReturn(List.of(a));

    ImportacaoResponse r =
        service.importar(
            planilha(linha("100", "Ana", "TI", "NOTEBOOK", "SN1", "", "")), 2L, 7L, false);

    assertThat(r.cicloOrigemId()).isEqualTo(7L);
    assertThat(r.inalterados()).isEqualTo(1);
    assertThat(r.pendencias()).isEmpty();
    verify(cicloRepository, never()).findTopByIdLessThanOrderByIdDesc(any());
  }

  @Test
  void avisaQuandoOrigemNaoTemFotos() throws Exception {
    when(ativoRepository.findByCicloId(1L)).thenReturn(List.of(ativoOrigem(10L, "000123", "SN1", false)));

    ImportacaoResponse r =
        service.importar(
            planilha(linha("100", "Ana", "TI", "NOTEBOOK", "SN1", "", "")), 2L, null, false);

    assertThat(r.semFotoAnterior()).isEqualTo(1);
    assertThat(r.aviso()).contains("cicloOrigemId");
  }

  @Test
  void comparacaoIgnoraAcentoCaixaEPlaceholders() {
    assertThat(ImportacaoPlanilhaService.diferente("Tecnologia  da Informação", "TECNOLOGIA DA INFORMACAO")).isFalse();
    assertThat(ImportacaoPlanilhaService.diferente("N/A", "ABC")).isFalse();
    assertThat(ImportacaoPlanilhaService.diferente("", "ABC")).isFalse();
    assertThat(ImportacaoPlanilhaService.diferente("XYZ", "ABC")).isTrue();
  }

  @Test
  void numeroDeSerieIdentificaItemNovoSemGerarSemId() throws Exception {
    when(ativoRepository.findByCicloId(1L)).thenReturn(List.of());

    ImportacaoResponse r =
        service.importar(
            planilha(linha("100", "Ana", "TI", "MONITOR", "", "", "", "ABC123")), 2L, null, false);

    assertThat(r.criados()).isEqualTo(1);
    org.mockito.ArgumentCaptor<Ativo> captor = org.mockito.ArgumentCaptor.forClass(Ativo.class);
    verify(ativoRepository).save(captor.capture());
    assertThat(captor.getValue().getServiceTagSerial()).isNull();
    assertThat(captor.getValue().getNumeroSerie()).isEqualTo("ABC123");
  }

  @Test
  void numeroDeSerieCasaComItemDoCicloAnterior() throws Exception {
    Ativo a = ativoOrigem(10L, null, null, true);
    a.setNumeroSerie("ABC123");
    when(ativoRepository.findByCicloId(1L)).thenReturn(List.of(a));

    ImportacaoResponse r =
        service.importar(
            planilha(linha("100", "Ana", "TI", "NOTEBOOK", "", "", "", "abc123")), 2L, null, false);

    assertThat(r.inalterados()).isEqualTo(1);
    assertThat(r.criados()).isZero();
  }

  @Test
  void semNenhumIdentificadorGeraServiceTagSemId() throws Exception {
    when(ativoRepository.findByCicloId(1L)).thenReturn(List.of());

    service.importar(planilha(linha("100", "Ana", "TI", "MONITOR", "", "", "", "")), 2L, null, false);

    org.mockito.ArgumentCaptor<Ativo> captor = org.mockito.ArgumentCaptor.forClass(Ativo.class);
    verify(ativoRepository).save(captor.capture());
    assertThat(captor.getValue().getServiceTagSerial()).startsWith("EQUIPAMENTO_SEM_ID_");
  }

  @Test
  void soDadosComplementaresMudamNaoPedemFoto() throws Exception {
    Ativo a = ativoOrigem(10L, "000123", "SN1", true);
    a.setFabricante("Dell");
    when(ativoRepository.findByCicloId(1L)).thenReturn(List.of(a));

    ImportacaoResponse r =
        service.importar(
            planilha(linha("100", "Ana", "TI", "NOTEBOOK", "SN1", "", "", "", "Dell Inc.")),
            2L,
            null,
            false);

    assertThat(r.inalterados()).isEqualTo(1);
    assertThat(r.precisamFoto()).isZero();
    assertThat(r.dadosAjustados()).isEqualTo(1);
    assertThat(r.ajustesPorCampo()).containsEntry("FABRICANTE", 1);
    assertThat(origemSalva()).isNull();
  }

  @Test
  void mudancaDeStatusNaoPedeFoto() throws Exception {
    when(ativoRepository.findByCicloId(1L)).thenReturn(List.of(ativoOrigem(10L, "000123", "SN1", true)));

    ImportacaoResponse r =
        service.importar(
            planilha(linha("100", "Ana", "TI", "NOTEBOOK", "SN1", "", "EM ESTOQUE")), 2L, null, false);

    assertThat(r.inalterados()).isEqualTo(1);
    assertThat(r.precisamFoto()).isZero();
    assertThat(r.ajustesPorCampo()).containsEntry("STATUS", 1);
    assertThat(origemSalva()).isNull();
  }

  @Test
  void mudancaDeSetorPedeFoto() throws Exception {
    when(ativoRepository.findByCicloId(1L)).thenReturn(List.of(ativoOrigem(10L, "000123", "SN1", true)));
    when(setorRepository.findByNomeIgnoreCase("COA")).thenReturn(Optional.of(Setor.builder().id(2L).nome("COA").build()));

    ImportacaoResponse r =
        service.importar(
            planilha(linha("100", "Ana", "COA", "NOTEBOOK", "SN1", "", "")), 2L, null, false);

    assertThat(r.atualizados()).isEqualTo(1);
    assertThat(r.pendencias().get(0).camposAlterados()).containsExactly("SETOR: 'TI' → 'COA'");
  }

  @Test
  void itemNovoGravaNotaFiscalRecebidoEObservacao() throws Exception {
    when(ativoRepository.findByCicloId(1L)).thenReturn(List.of());

    service.importar(
        planilha(
            linha("100", "Ana", "TI", "MONITOR", "SN9", "", "", "", "", "10204", "10204-1", "11/28/2025", "PC BAUMER")),
        2L,
        null,
        false);

    org.mockito.ArgumentCaptor<Ativo> captor = org.mockito.ArgumentCaptor.forClass(Ativo.class);
    verify(ativoRepository).save(captor.capture());
    Ativo salvo = captor.getValue();
    assertThat(salvo.getNotaFiscal()).isEqualTo("10204");
    assertThat(salvo.getNotaFiscalSe()).isEqualTo("10204-1");
    assertThat(salvo.getRecebido()).isEqualTo(java.time.LocalDate.of(2025, 11, 28));
    assertThat(salvo.getObservacao()).isEqualTo("PC BAUMER");
  }

  @Test
  void notaFiscalERecebidoDiferentesSaoAjustesESemPedirFoto() throws Exception {
    Ativo a = ativoOrigem(10L, "000123", "SN1", true);
    a.setNotaFiscal("111");
    when(ativoRepository.findByCicloId(1L)).thenReturn(List.of(a));

    ImportacaoResponse r =
        service.importar(
            planilha(linha("100", "Ana", "TI", "NOTEBOOK", "SN1", "", "", "", "", "222", "", "2026-03-02", "")),
            2L,
            null,
            false);

    assertThat(r.inalterados()).isEqualTo(1);
    assertThat(r.precisamFoto()).isZero();
    assertThat(r.ajustesPorCampo()).containsEntry("NOTA FISCAL", 1).containsEntry("RECEBIDO", 1);
    org.mockito.ArgumentCaptor<Ativo> captor = org.mockito.ArgumentCaptor.forClass(Ativo.class);
    verify(ativoRepository).save(captor.capture());
    assertThat(captor.getValue().getNotaFiscal()).isEqualTo("222");
    assertThat(captor.getValue().getRecebido()).isEqualTo(java.time.LocalDate.of(2026, 3, 2));
  }

  @Test
  void dataInvalidaGeraErroDeLinha() throws Exception {
    when(ativoRepository.findByCicloId(1L)).thenReturn(List.of());

    ImportacaoResponse r =
        service.importar(
            planilha(linha("100", "Ana", "TI", "MONITOR", "SN9", "", "", "", "", "", "", "ontem", "")),
            2L,
            null,
            false);

    assertThat(r.erros()).isEqualTo(1);
    assertThat(r.pendencias().get(0).mensagem()).contains("RECEBIDO");
  }

  @Test
  void parseDataAceitaFormatosDaPlanilha() {
    assertThat(ImportacaoPlanilhaService.parseData("2026-03-02")).isEqualTo(java.time.LocalDate.of(2026, 3, 2));
    assertThat(ImportacaoPlanilhaService.parseData("11/28/2025")).isEqualTo(java.time.LocalDate.of(2025, 11, 28));
    assertThat(ImportacaoPlanilhaService.parseData("28/11/2025")).isEqualTo(java.time.LocalDate.of(2025, 11, 28));
    assertThat(ImportacaoPlanilhaService.parseData("03/04/2025")).isEqualTo(java.time.LocalDate.of(2025, 4, 3));
    assertThat(ImportacaoPlanilhaService.parseData("")).isNull();
    assertThat(ImportacaoPlanilhaService.parseData("N/A")).isNull();
    assertThatThrownBy(() -> ImportacaoPlanilhaService.parseData("31/02/2025"))
        .isInstanceOf(IllegalArgumentException.class);
  }

  @Test
  void patrimonioSemZerosEquivaleAoGravado() {
    assertThat(ImportacaoPlanilhaService.chavePatrimonio("000123")).isEqualTo("123");
    assertThat(ImportacaoPlanilhaService.gravarPatrimonio("123")).isEqualTo("000123");
  }
}
