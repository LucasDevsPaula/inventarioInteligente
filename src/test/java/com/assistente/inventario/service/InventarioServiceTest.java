package com.assistente.inventario.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

import com.assistente.inventario.dto.CadastroItemRequest;
import com.assistente.inventario.dto.DadosExtraidosFotoDto;
import com.assistente.inventario.dto.FotoAtivoResponse;
import com.assistente.inventario.model.RegistroInventario;
import com.assistente.inventario.dto.ItemInventarioResponse;
import com.assistente.inventario.model.Ativo;
import com.assistente.inventario.model.CicloInventario;
import com.assistente.inventario.model.Colaborador;
import com.assistente.inventario.model.enums.TipoEquipamento;
import com.assistente.inventario.repository.AtivoRepository;
import com.assistente.inventario.repository.CicloInventarioRepository;
import com.assistente.inventario.repository.ColaboradorRepository;
import com.assistente.inventario.repository.RegistroInventarioRepository;
import com.assistente.inventario.repository.SetorRepository;
import java.io.ByteArrayInputStream;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import org.apache.poi.ss.usermodel.FillPatternType;
import org.apache.poi.ss.usermodel.IndexedColors;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.web.multipart.MultipartFile;

@ExtendWith(MockitoExtension.class)
class InventarioServiceTest {

  @Mock private ColaboradorRepository colaboradorRepository;
  @Mock private AtivoRepository ativoRepository;
  @Mock private RegistroInventarioRepository registroInventarioRepository;
  @Mock private SetorRepository setorRepository;
  @Mock private CicloInventarioRepository cicloInventarioRepository;
  @Mock private GeminiVisionService geminiVisionService;
  @Mock private FotoStorageService fotoStorageService;
  @InjectMocks private InventarioService service;

  private Colaborador ana;
  private CicloInventario ciclo2;
  private DadosExtraidosFotoDto dadosIa;
  private MultipartFile foto;

  @BeforeEach
  void setUp() {
    ana = Colaborador.builder().id(1L).matricula("100").nome("Ana").cargo("Analista").build();
    ciclo2 = CicloInventario.builder().id(2L).nome("Ciclo 2").build();
    dadosIa =
        new DadosExtraidosFotoDto(
            "NOTEBOOK", "Dell", "Latitude", "P1", null, null, null, null, null, null, null);
    foto = mock(MultipartFile.class);
  }

  @Test
  void fotoSemCicloCadastradoEhRecusadaSemChamarIa() {
    when(cicloInventarioRepository.findTopByOrderByIdDesc()).thenReturn(Optional.empty());

    assertThatThrownBy(() -> service.processarItem(requisicao()))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("Crie um ciclo");
    verifyNoInteractions(geminiVisionService, ativoRepository);
  }

  @Test
  void buscaDeAtivoExisteSoDentroDoCicloMaisRecente() throws Exception {
    stubCicloEIa();
    when(ativoRepository.buscarExistentes(2L, "P1", null, null)).thenReturn(List.of());
    when(ativoRepository.save(any(Ativo.class))).thenAnswer(inv -> inv.getArgument(0));

    service.processarItem(requisicao());

    verify(ativoRepository).buscarExistentes(2L, "P1", null, null);
  }

  @Test
  void ativoNovoEhCriadoNoCicloMaisRecente() throws Exception {
    stubCicloEIa();
    when(ativoRepository.buscarExistentes(2L, "P1", null, null)).thenReturn(List.of());
    when(ativoRepository.save(any(Ativo.class))).thenAnswer(inv -> inv.getArgument(0));

    service.processarItem(requisicao());

    ArgumentCaptor<Ativo> captor = ArgumentCaptor.forClass(Ativo.class);
    verify(ativoRepository).save(captor.capture());
    assertThat(captor.getValue().getCiclo()).isSameAs(ciclo2);
  }

  @Test
  void ativoJaExistenteNoCicloEhAtualizadoEmVezDeDuplicar() throws Exception {
    stubCicloEIa();
    Ativo existente = Ativo.builder().id(50L).patrimonio("P1").ciclo(ciclo2).build();
    when(ativoRepository.buscarExistentes(2L, "P1", null, null)).thenReturn(List.of(existente));
    when(ativoRepository.save(any(Ativo.class))).thenAnswer(inv -> inv.getArgument(0));

    ItemInventarioResponse resp = service.processarItem(requisicao());

    assertThat(resp.ativoId()).isEqualTo(50L);
    verify(ativoRepository, times(1)).save(any(Ativo.class));
  }

  @Test
  void duplicadaExistenteNaoDerrubaAFoto() throws Exception {
    stubCicloEIa();
    Ativo primeiro = Ativo.builder().id(7L).ciclo(ciclo2).build();
    Ativo segundo = Ativo.builder().id(8L).ciclo(ciclo2).build();
    when(ativoRepository.buscarExistentes(2L, "P1", null, null))
        .thenReturn(List.of(primeiro, segundo));
    when(ativoRepository.save(any(Ativo.class))).thenAnswer(inv -> inv.getArgument(0));

    ItemInventarioResponse resp = service.processarItem(requisicao());

    assertThat(resp.ativoId()).isEqualTo(7L);
  }

  @Test
  void exportarExcelTrazSoOsAtivosDoCicloPedido() throws Exception {
    Ativo a1 = Ativo.builder().id(1L).patrimonio("P1").tipoEquipamento(TipoEquipamento.OUTRO).build();
    Ativo a2 = Ativo.builder().id(2L).patrimonio("P2").tipoEquipamento(TipoEquipamento.OUTRO).build();
    when(ativoRepository.findByCicloId(2L)).thenReturn(List.of(a1, a2));

    byte[] xlsx = service.exportarExcel(2L);

    verify(ativoRepository).findByCicloId(2L);
    verify(ativoRepository, never()).findAll();
    try (XSSFWorkbook wb = new XSSFWorkbook(new ByteArrayInputStream(xlsx))) {
      Sheet sheet = wb.getSheetAt(0);
      // 1 linha de cabeçalho + 2 ativos do ciclo
      assertThat(sheet.getLastRowNum()).isEqualTo(2);
    }
  }

  @Test
  void exportarExcelPintaAlteradosDeAmareloENovosDeLaranja() throws Exception {
    Ativo alterado = Ativo.builder().id(1L).tipoEquipamento(TipoEquipamento.OUTRO).origemImportacao("ALTERADO").camposAlteradosImportacao("SETOR,STATUS").build();
    Ativo novo = Ativo.builder().id(2L).tipoEquipamento(TipoEquipamento.OUTRO).origemImportacao("NOVO").build();
    Ativo comum = Ativo.builder().id(3L).tipoEquipamento(TipoEquipamento.OUTRO).build();
    when(ativoRepository.findByCicloId(4L)).thenReturn(List.of(alterado, novo, comum));

    byte[] xlsx = service.exportarExcel(4L);

    try (XSSFWorkbook wb = new XSSFWorkbook(new ByteArrayInputStream(xlsx))) {
      Sheet sheet = wb.getSheetAt(0);
      // ALTERADO: só SETOR (3) e STATUS (16) em amarelo
      assertThat(sheet.getRow(1).getCell(3).getCellStyle().getFillForegroundColor())
          .isEqualTo(IndexedColors.YELLOW.getIndex());
      assertThat(sheet.getRow(1).getCell(16).getCellStyle().getFillForegroundColor())
          .isEqualTo(IndexedColors.YELLOW.getIndex());
      assertThat(sheet.getRow(1).getCell(0).getCellStyle().getFillPattern())
          .isEqualTo(FillPatternType.NO_FILL);
      // NOVO: linha inteira laranja
      for (int col : new int[] {0, 23}) {
        assertThat(sheet.getRow(2).getCell(col).getCellStyle().getFillForegroundColor())
            .isEqualTo(IndexedColors.LIGHT_ORANGE.getIndex());
        assertThat(sheet.getRow(3).getCell(col).getCellStyle().getFillPattern())
            .isEqualTo(FillPatternType.NO_FILL);
      }
    }
  }

  @Test
  void exportarExcelTrazNotaFiscalRecebidoEObservacaoEDeixaVazioQuandoNulo() throws Exception {
    Ativo cheio =
        Ativo.builder().id(1L).tipoEquipamento(TipoEquipamento.OUTRO).notaFiscal("10204")
            .notaFiscalSe("10204-1").recebido(java.time.LocalDate.of(2025, 11, 28))
            .observacao("PC BAUMER").build();
    Ativo vazio = Ativo.builder().id(2L).tipoEquipamento(TipoEquipamento.OUTRO).build();
    when(ativoRepository.findByCicloId(4L)).thenReturn(List.of(cheio, vazio));

    byte[] xlsx = service.exportarExcel(4L);

    try (XSSFWorkbook wb = new XSSFWorkbook(new ByteArrayInputStream(xlsx))) {
      Sheet sheet = wb.getSheetAt(0);
      assertThat(sheet.getRow(1).getCell(12).getStringCellValue()).isEqualTo("10204");
      assertThat(sheet.getRow(1).getCell(13).getStringCellValue()).isEqualTo("10204-1");
      assertThat(sheet.getRow(1).getCell(18).getStringCellValue()).isEqualTo("28/11/2025");
      assertThat(sheet.getRow(1).getCell(21).getStringCellValue()).isEqualTo("PC BAUMER");
      for (int col : new int[] {12, 13, 18, 21}) {
        assertThat(sheet.getRow(2).getCell(col).getStringCellValue()).isEmpty();
      }
    }
  }

  private Ativo ativoSemFoto() {
    return Ativo.builder()
        .id(7L)
        .ciclo(ciclo2)
        .tipoEquipamento(TipoEquipamento.NOTEBOOK)
        .patrimonio("000123")
        .serviceTagSerial("SN1")
        .temFoto(false)
        .build();
  }

  @Test
  void anexarFotosSalvaRenomeiaRegistraEMarcaTemFoto() throws Exception {
    Ativo ativo = ativoSemFoto();
    when(ativoRepository.findById(7L)).thenReturn(Optional.of(ativo));
    when(registroInventarioRepository.findByAtivoIdOrderByCriadoEmDesc(7L)).thenReturn(List.of());
    when(foto.isEmpty()).thenReturn(false);
    when(foto.getOriginalFilename()).thenReturn("IMG_1.jpg");
    when(fotoStorageService.gerarNomePadrao(eq("NOTEBOOK"), any(), eq("IMG_1.jpg"), eq(1), eq(1)))
        .thenReturn("NOTEBOOK - 000123 - SN1.jpg");
    when(fotoStorageService.resolverNomeLivre("NOTEBOOK - 000123 - SN1.jpg", 2L))
        .thenReturn("NOTEBOOK - 000123 - SN1 - CICLO 2.jpg");
    when(fotoStorageService.salvarFoto(any(), eq("NOTEBOOK - 000123 - SN1 - CICLO 2.jpg")))
        .thenReturn(Path.of("fotos/x.jpg"));

    FotoAtivoResponse r = service.anexarFotos(7L, List.of(foto));

    assertThat(r.nomesArquivos()).containsExactly("NOTEBOOK - 000123 - SN1 - CICLO 2.jpg");
    assertThat(r.temFoto()).isTrue();
    assertThat(ativo.getTemFoto()).isTrue();
    ArgumentCaptor<RegistroInventario> captor = ArgumentCaptor.forClass(RegistroInventario.class);
    verify(registroInventarioRepository).save(captor.capture());
    assertThat(captor.getValue().getAtivo()).isSameAs(ativo);
    assertThat(captor.getValue().getNomeArquivoOriginal()).isEqualTo("IMG_1.jpg");
    verifyNoInteractions(geminiVisionService);
  }

  @Test
  void anexarFotosContinuaANumeracaoDasFotosExistentes() throws Exception {
    when(ativoRepository.findById(7L)).thenReturn(Optional.of(ativoSemFoto()));
    when(registroInventarioRepository.findByAtivoIdOrderByCriadoEmDesc(7L))
        .thenReturn(List.of(RegistroInventario.builder().id(1L).build()));
    when(foto.isEmpty()).thenReturn(false);
    when(foto.getOriginalFilename()).thenReturn("b.jpg");
    when(fotoStorageService.gerarNomePadrao(any(), any(), any(), eq(2), eq(2))).thenReturn("n.jpg");
    when(fotoStorageService.resolverNomeLivre(any(), any())).thenAnswer(inv -> inv.getArgument(0));
    when(fotoStorageService.salvarFoto(any(), any())).thenReturn(Path.of("fotos/n.jpg"));

    FotoAtivoResponse r = service.anexarFotos(7L, List.of(foto));

    assertThat(r.totalFotos()).isEqualTo(2);
    verify(fotoStorageService).gerarNomePadrao(any(), any(), any(), eq(2), eq(2));
  }

  @Test
  void anexarFotosAtivoInexistenteRetorna404() {
    when(ativoRepository.findById(99L)).thenReturn(Optional.empty());

    assertThatThrownBy(() -> service.anexarFotos(99L, List.of(foto)))
        .isInstanceOf(com.assistente.inventario.errors.RecursoNaoEncontradoException.class);
  }

  @Test
  void anexarFotosSemArquivoEhRecusado() {
    when(ativoRepository.findById(7L)).thenReturn(Optional.of(ativoSemFoto()));
    when(foto.isEmpty()).thenReturn(true);

    assertThatThrownBy(() -> service.anexarFotos(7L, List.of(foto)))
        .isInstanceOf(IllegalArgumentException.class);
    verify(ativoRepository, never()).save(any());
  }

  private void stubCicloEIa() throws Exception {
    when(cicloInventarioRepository.findTopByOrderByIdDesc()).thenReturn(Optional.of(ciclo2));
    when(colaboradorRepository.findByMatricula("100")).thenReturn(Optional.of(ana));
    when(geminiVisionService.extrairDados(anyList(), any())).thenReturn(dadosIa);
    when(fotoStorageService.gerarNomePadrao(any(), any(), any(), anyInt(), anyInt()))
        .thenReturn("NOTEBOOK_P1_1.jpg");
    when(fotoStorageService.salvarFoto(any(), any())).thenReturn(Path.of("fotos/x.jpg"));
  }

  private CadastroItemRequest requisicao() {
    return new CadastroItemRequest("100", null, TipoEquipamento.NOTEBOOK, List.of(foto));
  }

  @Test
  void fotoSalvaMarcaAtivoComTemFoto() throws Exception {
    stubCicloEIa();
    when(ativoRepository.buscarExistentes(2L, "P1", null, null)).thenReturn(List.of());
    when(ativoRepository.save(any(Ativo.class))).thenAnswer(inv -> inv.getArgument(0));

    service.processarItem(requisicao());

    ArgumentCaptor<Ativo> captor = ArgumentCaptor.forClass(Ativo.class);
    verify(ativoRepository).save(captor.capture());
    assertThat(captor.getValue().getTemFoto()).isTrue();
  }
}
