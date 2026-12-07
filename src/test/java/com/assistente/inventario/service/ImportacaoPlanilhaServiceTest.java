package com.assistente.inventario.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

import com.assistente.inventario.dto.ImportacaoResponse;
import com.assistente.inventario.dto.LinhaImportacao;
import com.assistente.inventario.errors.RecursoNaoEncontradoException;
import com.assistente.inventario.model.Ativo;
import com.assistente.inventario.model.CicloInventario;
import com.assistente.inventario.model.Colaborador;
import com.assistente.inventario.model.Setor;
import com.assistente.inventario.model.enums.TipoEquipamento;
import com.assistente.inventario.repository.AtivoRepository;
import com.assistente.inventario.repository.CicloInventarioRepository;
import com.assistente.inventario.repository.ColaboradorRepository;
import com.assistente.inventario.repository.SetorRepository;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.mock.web.MockMultipartFile;

@ExtendWith(MockitoExtension.class)
class ImportacaoPlanilhaServiceTest {

  @Mock private CicloInventarioRepository cicloRepository;
  @Mock private AtivoRepository ativoRepository;
  @Mock private ColaboradorRepository colaboradorRepository;
  @Mock private SetorRepository setorRepository;
  @InjectMocks private ImportacaoPlanilhaService service;

  private CicloInventario ciclo;
  private Colaborador ely;

  @BeforeEach
  void setUp() {
    ciclo = CicloInventario.builder().id(2L).nome("Ciclo 2").build();
    ely = Colaborador.builder().id(1L).matricula("7").nome("ELY CESAR MENDONÇA GOMES JR").cargo("COORD").build();
    lenient().when(cicloRepository.findById(2L)).thenReturn(Optional.of(ciclo));
    lenient().when(ativoRepository.findByCicloId(2L)).thenReturn(new ArrayList<>());
    lenient().when(ativoRepository.save(any(Ativo.class))).thenAnswer(inv -> {
      Ativo a = inv.getArgument(0);
      if (a.getId() == null) a.setId(100L);
      return a;
    });
    lenient().when(colaboradorRepository.findByMatricula("7")).thenReturn(Optional.of(ely));
    lenient().when(colaboradorRepository.save(any(Colaborador.class))).thenAnswer(inv -> inv.getArgument(0));
    lenient().when(setorRepository.findByNomeIgnoreCase(any())).thenReturn(Optional.empty());
    lenient().when(setorRepository.save(any(Setor.class))).thenAnswer(inv -> inv.getArgument(0));
  }

  @Test
  void patrimonioSemZerosCasaComOBancoEViraJaExiste() throws Exception {
    when(ativoRepository.findByCicloId(2L)).thenReturn(new ArrayList<>(List.of(
        Ativo.builder().id(9L).patrimonio("050219").build())));

    ImportacaoResponse resp = service.importar(arquivo(linha("MATRÍCULA", "7", "EQUIPAMENTO", "DESKTOP", "PATRIMÔNIO", "50219")), 2L, false);

    assertThat(resp.jaExistem()).isEqualTo(1);
    assertThat(resp.linhas().get(0).ativoId()).isEqualTo(9L);
    verify(ativoRepository, never()).save(any());
  }

  @Test
  void patrimonioNovoNumericoEhGravadoComSeisDigitos() throws Exception {
    ImportacaoResponse resp = service.importar(arquivo(linha("MATRÍCULA", "7", "EQUIPAMENTO", "DESKTOP", "PATRIMÔNIO", "1234")), 2L, false);

    assertThat(resp.criados()).isEqualTo(1);
    ArgumentCaptor<Ativo> captor = ArgumentCaptor.forClass(Ativo.class);
    verify(ativoRepository).save(captor.capture());
    assertThat(captor.getValue().getPatrimonio()).isEqualTo("001234");
    assertThat(captor.getValue().getCiclo()).isSameAs(ciclo);
  }

  @Test
  void linhasSemIdentificadorRecebemServiceTagSequencial() throws Exception {
    ImportacaoResponse resp = service.importar(arquivo(
        linha("MATRÍCULA", "7", "EQUIPAMENTO", "CELULAR", "MODELO", "A"),
        linha("MATRÍCULA", "7", "EQUIPAMENTO", "CELULAR", "MODELO", "B", "OBSERVAÇÃO", "PC BAUMER")), 2L, false);

    assertThat(resp.criados()).isEqualTo(2);
    ArgumentCaptor<Ativo> captor = ArgumentCaptor.forClass(Ativo.class);
    verify(ativoRepository, times(2)).save(captor.capture());
    assertThat(captor.getAllValues().get(0).getServiceTagSerial()).isEqualTo("EQUIPAMENTO_SEM_ID_1");
    assertThat(captor.getAllValues().get(1).getServiceTagSerial()).isEqualTo("EQUIPAMENTO_SEM_ID_2");
    assertThat(captor.getAllValues().get(0).getObservacao()).isNull();
    assertThat(captor.getAllValues().get(1).getObservacao()).isEqualTo("PC BAUMER");
    assertThat(resp.linhas().get(0).mensagem()).contains("EQUIPAMENTO_SEM_ID_1");
  }

  @Test
  void reimportarPlanilhaComLinhasSemIdentificadorNaoDuplica() throws Exception {
    Ativo jaSalvo = Ativo.builder().id(50L).serviceTagSerial("EQUIPAMENTO_SEM_ID_1").build();
    when(ativoRepository.findByCicloId(2L)).thenReturn(new ArrayList<>(List.of(jaSalvo)));

    ImportacaoResponse resp = service.importar(arquivo(
        linha("MATRÍCULA", "7", "EQUIPAMENTO", "CELULAR", "MODELO", "A"),
        linha("MATRÍCULA", "7", "EQUIPAMENTO", "CELULAR", "MODELO", "B")), 2L, false);

    assertThat(resp.jaExistem()).isEqualTo(1);
    assertThat(resp.linhas().get(0).ativoId()).isEqualTo(50L);
    assertThat(resp.criados()).isEqualTo(1);
    ArgumentCaptor<Ativo> captor = ArgumentCaptor.forClass(Ativo.class);
    verify(ativoRepository).save(captor.capture());
    assertThat(captor.getValue().getServiceTagSerial()).isEqualTo("EQUIPAMENTO_SEM_ID_2");
  }

  @Test
  void equipamentoDesconhecidoViraErroNaLinha() throws Exception {
    ImportacaoResponse resp = service.importar(arquivo(linha("MATRÍCULA", "7", "EQUIPAMENTO", "XPTO", "PATRIMÔNIO", "5")), 2L, false);

    assertThat(resp.erros()).isEqualTo(1);
    assertThat(resp.linhas().get(0).status()).isEqualTo("ERRO");
    assertThat(resp.linhas().get(0).mensagem()).contains("não reconhecido");
    verify(ativoRepository, never()).save(any());
  }

  @Test
  void aliasesDeEquipamentoSaoReconhecidos() {
    assertThat(ImportacaoPlanilhaService.resolverTipo("AR CONDICIONADO")).isEqualTo(TipoEquipamento.CONDICIONADOR_DE_AR);
    assertThat(ImportacaoPlanilhaService.resolverTipo("CÂMERA")).isEqualTo(TipoEquipamento.CAMERA);
    assertThat(ImportacaoPlanilhaService.resolverTipo("CABO IDRAC")).isEqualTo(TipoEquipamento.CABO_IDRAC);
    assertThat(ImportacaoPlanilhaService.resolverTipo("ORELHA DE SWITCH")).isEqualTo(TipoEquipamento.ORELHA_DE_SWITCH);
  }

  @Test
  void matriculaComNomeDiferenteDoCadastroViraErro() throws Exception {
    ImportacaoResponse resp = service.importar(arquivo(linha("MATRÍCULA", "7", "NOME", "BRUNO DUARTE", "EQUIPAMENTO", "DESKTOP", "PATRIMÔNIO", "5")), 2L, false);

    assertThat(resp.erros()).isEqualTo(1);
    assertThat(resp.linhas().get(0).mensagem()).contains("cadastrada como 'ELY CESAR MENDONÇA GOMES JR'");
  }

  @Test
  void colaboradorInexistenteEhCriadoComNomeECargo() throws Exception {
    when(colaboradorRepository.findByMatricula("800")).thenReturn(Optional.empty());
    when(colaboradorRepository.findByNomeIgnoreCase("NOVO FUNC")).thenReturn(Optional.empty());

    ImportacaoResponse resp = service.importar(arquivo(linha(
        "MATRÍCULA", "800", "NOME", "NOVO FUNC", "CARGO", "Técnico", "EQUIPAMENTO", "MOUSE", "PATRIMÔNIO", "77")), 2L, false);

    assertThat(resp.criados()).isEqualTo(1);
    ArgumentCaptor<Colaborador> captor = ArgumentCaptor.forClass(Colaborador.class);
    verify(colaboradorRepository).save(captor.capture());
    assertThat(captor.getValue().getMatricula()).isEqualTo("800");
    assertThat(captor.getValue().getCargo()).isEqualTo("Técnico");
  }

  @Test
  void colaboradorNovoSemNomeOuCargoViraErro() throws Exception {
    when(colaboradorRepository.findByMatricula("800")).thenReturn(Optional.empty());

    ImportacaoResponse resp = service.importar(arquivo(linha("MATRÍCULA", "800", "EQUIPAMENTO", "MOUSE", "PATRIMÔNIO", "77")), 2L, false);

    assertThat(resp.erros()).isEqualTo(1);
    assertThat(resp.linhas().get(0).mensagem()).contains("exige NOME e CARGO");
  }

  @Test
  void mesmoPatrimonioRepetidoNaPlanilhaVaiParaJaExisteRepetido() throws Exception {
    ImportacaoResponse resp = service.importar(arquivo(
        linha("MATRÍCULA", "7", "EQUIPAMENTO", "MOUSE", "PATRIMÔNIO", "26276"),
        linha("MATRÍCULA", "7", "EQUIPAMENTO", "MOUSE", "PATRIMÔNIO", "26276")), 2L, false);

    assertThat(resp.criados()).isEqualTo(1);
    assertThat(resp.jaExistem()).isEqualTo(1);
    assertThat(resp.linhas().get(1).mensagem()).isEqualTo("repetido na planilha");
  }

  @Test
  void simularValidaSemGravarNada() throws Exception {
    ImportacaoResponse resp = service.importar(arquivo(
        linha("MATRÍCULA", "7", "EQUIPAMENTO", "MOUSE", "PATRIMÔNIO", "5"),
        linha("MATRÍCULA", "7", "EQUIPAMENTO", "XPTO", "PATRIMÔNIO", "6")), 2L, true);

    assertThat(resp.simulacao()).isTrue();
    assertThat(resp.criados()).isEqualTo(1);
    assertThat(resp.erros()).isEqualTo(1);
    verify(ativoRepository, never()).save(any());
    verify(setorRepository, never()).save(any());
  }

  @Test
  void statusDaPlanilhaEhConvertidoParaOFormatoDoBanco() throws Exception {
    service.importar(arquivo(
        linha("MATRÍCULA", "7", "EQUIPAMENTO", "MOUSE", "PATRIMÔNIO", "1", "STATUS", "EM USO"),
        linha("MATRÍCULA", "7", "EQUIPAMENTO", "MOUSE", "PATRIMÔNIO", "2", "STATUS", "EM ESTOQUE")), 2L, false);

    ArgumentCaptor<Ativo> captor = ArgumentCaptor.forClass(Ativo.class);
    verify(ativoRepository, times(2)).save(captor.capture());
    assertThat(captor.getAllValues().get(0).getStatus()).isEqualTo("EM_USO");
    assertThat(captor.getAllValues().get(1).getStatus()).isEqualTo("EM_ESTOQUE");
  }

  @Test
  void cicloInexistenteRetorna404() {
    when(cicloRepository.findById(99L)).thenReturn(Optional.empty());

    assertThatThrownBy(() -> service.importar(arquivo(linha("MATRÍCULA", "7", "EQUIPAMENTO", "MOUSE")), 99L, false))
        .isInstanceOf(RecursoNaoEncontradoException.class);
  }

  @Test
  void planilhaSemCabecalhoObrigatorioEhRecusada() throws Exception {
    MockMultipartFile sem = new MockMultipartFile("arquivo", "x.xlsx", "application/octet-stream", bytes(List.of("NOME"), List.of("Ana")));

    assertThatThrownBy(() -> service.importar(sem, 2L, false)).isInstanceOf(IllegalArgumentException.class);
  }

  @Test
  void modeloTemOsCabecalhosDaExportacao() throws Exception {
    try (XSSFWorkbook wb = new XSSFWorkbook(new ByteArrayInputStream(service.gerarModelo()))) {
      Row header = wb.getSheetAt(0).getRow(0);
      assertThat(header.getCell(0).getStringCellValue()).isEqualTo("MATRÍCULA");
      assertThat((int) header.getLastCellNum()).isEqualTo(ImportacaoPlanilhaService.CABECALHOS.size());
    }
  }

  // ---- helpers ----

  private static Map<String, String> linha(String... pares) {
    Map<String, String> m = new java.util.LinkedHashMap<>();
    for (int i = 0; i < pares.length; i += 2) m.put(pares[i], pares[i + 1]);
    return m;
  }

  @SafeVarargs
  private static MockMultipartFile arquivo(Map<String, String>... linhas) throws Exception {
    List<String> cabecalho = ImportacaoPlanilhaService.CABECALHOS;
    List<List<String>> corpo = new ArrayList<>();
    for (Map<String, String> l : linhas) {
      List<String> valores = new ArrayList<>();
      for (String c : cabecalho) valores.add(l.getOrDefault(c, ""));
      corpo.add(valores);
    }
    return new MockMultipartFile("arquivo", "inv.xlsx",
        "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
        bytes(cabecalho, corpo.toArray(new List[0])));
  }

  @SafeVarargs
  private static byte[] bytes(List<String> cabecalho, List<String>... linhas) throws Exception {
    try (XSSFWorkbook wb = new XSSFWorkbook(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
      Sheet sheet = wb.createSheet("Inventário");
      Row h = sheet.createRow(0);
      for (int i = 0; i < cabecalho.size(); i++) h.createCell(i).setCellValue(cabecalho.get(i));
      int r = 1;
      for (List<String> valores : linhas) {
        Row row = sheet.createRow(r++);
        for (int i = 0; i < valores.size(); i++) {
          if (!valores.get(i).isEmpty()) row.createCell(i).setCellValue(valores.get(i));
        }
      }
      wb.write(out);
      return out.toByteArray();
    }
  }
}
