package com.assistente.inventario.service;

import com.assistente.inventario.dto.*;
import com.assistente.inventario.errors.RecursoNaoEncontradoException;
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
import jakarta.transaction.Transactional;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.poi.ss.usermodel.*;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;
import org.springframework.web.multipart.MultipartFile;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;

@Slf4j
@Service
@RequiredArgsConstructor
public class InventarioService {

  private final ColaboradorRepository colaboradorRepository;
  private final AtivoRepository ativoRepository;
  private final RegistroInventarioRepository registroInventarioRepository;
  private final SetorRepository setorRepository;
  private final GeminiVisionService geminiVisionService;
  private final FotoStorageService fotoStorageService;
  private final CicloInventarioRepository cicloInventarioRepository;

  @Transactional
  public ItemInventarioResponse processarItem(CadastroItemRequest request) throws IOException {
    if (request.fotos() == null || request.fotos().isEmpty()) {
      throw new IllegalArgumentException("É necessário enviar pelo menos uma foto do ativo.");
    }

    // Fotos entram sempre no ciclo mais recente; sem ciclo, nada é cadastrado
    CicloInventario cicloAtual = buscarCicloAtual();

    // Valida a matrícula antes da chamada à IA, para não gastar requisições com cadastro inválido
    Colaborador colaborador = buscarColaborador(request.matricula());

    // Extração visual multimodal com IA (1 ou mais fotos)
    DadosExtraidosFotoDto dadosIa =
        geminiVisionService.extrairDados(request.fotos(), request.tipoEquipamento());

    TipoEquipamento tipoFinal = request.tipoEquipamento();
    if (tipoFinal == null && dadosIa.equipamento() != null) {
      try {
        tipoFinal = TipoEquipamento.valueOf(dadosIa.equipamento().toUpperCase().trim());
      } catch (IllegalArgumentException e) {
        tipoFinal = TipoEquipamento.OUTRO;
      }
    }

    if (tipoFinal == null) {
      tipoFinal = TipoEquipamento.OUTRO;
    }

    String patrimonio = dadosIa.patrimonio() != null ? dadosIa.patrimonio().trim() : null;
    String serviceTagSerial = dadosIa.serviceTagSerial() != null ? dadosIa.serviceTagSerial().trim().toUpperCase() : null;
    String imei1 = dadosIa.imei1() != null ? dadosIa.imei1().trim() : null;
    Optional<Ativo> ativoExistente =
        ativoRepository.buscarExistentes(cicloAtual.getId(), patrimonio, serviceTagSerial, imei1)
            .stream()
            .findFirst();

    Ativo ativo = ativoExistente.orElseGet(Ativo::new);
    boolean ativoNovo = ativoExistente.isEmpty();
    ativo.setColaborador(colaborador);
    ativo.setCiclo(cicloAtual);
    // Setor pertence ao ativo: só altera se informado; em ativo novo, usa o setor do colaborador como padrão
    if (StringUtils.hasText(request.setorAtivo())) {
      ativo.setSetor(obterOuCriarSetor(request.setorAtivo()));
    } else if (ativoNovo && StringUtils.hasText(colaborador.getSetor())) {
      ativo.setSetor(obterOuCriarSetor(colaborador.getSetor()));
    }
    ativo.setTipoEquipamento(tipoFinal);
    ativo.setFabricante(dadosIa.fabricante());
    ativo.setModelo(dadosIa.modelo());
    ativo.setPatrimonio(dadosIa.patrimonio());
    ativo.setServiceTagSerial(dadosIa.serviceTagSerial());
    ativo.setNumeroSerie(dadosIa.numeroSerie());
    ativo.setImei1(dadosIa.imei1());
    ativo.setMacAddress(dadosIa.macAddress());
    ativo.setLinhaCorporativa(dadosIa.linhaCorporativa());
    ativo.setProcessador(dadosIa.processador());
    ativo.setStatus("EM_USO");

    Ativo ativoSalvo = ativoRepository.save(ativo);

    // Salvar e renomear fotos
    int totalFotos = request.fotos().size();
    List<String> nomesRenomeados = new ArrayList<>();
    List<String> caminhosSalvos = new ArrayList<>();

    for (int i = 0; i < totalFotos; i++) {
      MultipartFile foto = request.fotos().get(i);
      if (foto == null || foto.isEmpty()) continue;

      String nomeOriginal = foto.getOriginalFilename();
      String nomeRenomeado =
          fotoStorageService.gerarNomePadrao(
              tipoFinal.name(), dadosIa, nomeOriginal, i + 1, totalFotos);

      Path caminhoSalvo = fotoStorageService.salvarFoto(foto, nomeRenomeado);
      nomesRenomeados.add(nomeRenomeado);
      caminhosSalvos.add(caminhoSalvo.toString());

      RegistroInventario registro =
          RegistroInventario.builder()
              .ativo(ativoSalvo)
              .nomeArquivoOriginal(nomeOriginal)
              .nomeArquivoRenomeado(nomeRenomeado)
              .caminhoFoto(caminhoSalvo.toString())
              .build();

      registroInventarioRepository.save(registro);
    }

    if (!caminhosSalvos.isEmpty()) {
      ativoSalvo.setTemFoto(true);
    }

    return new ItemInventarioResponse(
        ativoSalvo.getId(),
        colaborador.getMatricula(),
        colaborador.getNome(),
        colaborador.getCargo(),
        colaborador.getSetor(),
        ativoSalvo.getSetor() != null ? ativoSalvo.getSetor().getNome() : null,
        ativoSalvo.getTipoEquipamento().name(),
        ativoSalvo.getFabricante(),
        ativoSalvo.getModelo(),
        ativoSalvo.getPatrimonio(),
        ativoSalvo.getServiceTagSerial(),
        ativoSalvo.getNumeroSerie(),
        ativoSalvo.getImei1(),
        ativoSalvo.getMacAddress(),
        ativoSalvo.getLinhaCorporativa(),
        ativoSalvo.getProcessador(),
        ativoSalvo.getStatus(),
        dadosIa.localizacao(),
        nomesRenomeados,
        caminhosSalvos,
        LocalDateTime.now());
  }

  /**
   * Anexa fotos a um ativo já cadastrado (sem IA): renomeia no padrão, grava em disco sem
   * sobrescrever arquivos existentes, registra no histórico e marca tem_foto=true.
   */
  @Transactional
  public FotoAtivoResponse anexarFotos(Long ativoId, List<MultipartFile> fotos) throws IOException {
    Ativo ativo =
        ativoRepository
            .findById(ativoId)
            .orElseThrow(
                () -> new RecursoNaoEncontradoException("Ativo não encontrado: " + ativoId));
    List<MultipartFile> validas =
        fotos == null ? List.of() : fotos.stream().filter(f -> f != null && !f.isEmpty()).toList();
    if (validas.isEmpty()) {
      throw new IllegalArgumentException("Envie pelo menos uma foto.");
    }

    DadosExtraidosFotoDto dados =
        new DadosExtraidosFotoDto(
            null,
            ativo.getFabricante(),
            ativo.getModelo(),
            ativo.getPatrimonio(),
            ativo.getServiceTagSerial(),
            ativo.getNumeroSerie(),
            ativo.getImei1(),
            ativo.getMacAddress(),
            ativo.getLinhaCorporativa(),
            ativo.getProcessador(),
            null);
    String tipo = ativo.getTipoEquipamento() != null ? ativo.getTipoEquipamento().name() : null;
    Long cicloId = ativo.getCiclo() != null ? ativo.getCiclo().getId() : null;

    // A numeração FOTO n continua a partir das fotos que o ativo já tem
    int existentes = registroInventarioRepository.findByAtivoIdOrderByCriadoEmDesc(ativoId).size();
    int total = existentes + validas.size();
    List<String> nomes = new ArrayList<>();
    List<String> caminhos = new ArrayList<>();

    for (int i = 0; i < validas.size(); i++) {
      MultipartFile foto = validas.get(i);
      String nomeOriginal = foto.getOriginalFilename();
      String nome =
          fotoStorageService.resolverNomeLivre(
              fotoStorageService.gerarNomePadrao(tipo, dados, nomeOriginal, existentes + i + 1, total),
              cicloId);
      Path caminho = fotoStorageService.salvarFoto(foto, nome);
      nomes.add(nome);
      caminhos.add(caminho.toString());

      registroInventarioRepository.save(
          RegistroInventario.builder()
              .ativo(ativo)
              .nomeArquivoOriginal(nomeOriginal)
              .nomeArquivoRenomeado(nome)
              .caminhoFoto(caminho.toString())
              .build());
    }

    ativo.setTemFoto(true);
    ativoRepository.save(ativo);
    return new FotoAtivoResponse(ativoId, true, nomes, caminhos, total);
  }

  private CicloInventario buscarCicloAtual() {
    return cicloInventarioRepository
        .findTopByOrderByIdDesc()
        .orElseThrow(
            () ->
                new IllegalArgumentException(
                    "Nenhum ciclo cadastrado. Crie um ciclo antes de enviar fotos."));
  }

  private Colaborador buscarColaborador(String matricula) {
    if (!StringUtils.hasText(matricula)) {
      throw new IllegalArgumentException("A matrícula do colaborador é obrigatória.");
    }
    String matriculaNormalizada = matricula.trim();
    return colaboradorRepository
        .findByMatricula(matriculaNormalizada)
        .orElseThrow(
            () ->
                new RecursoNaoEncontradoException(
                    "Colaborador não encontrado para a matrícula "
                        + matriculaNormalizada
                        + ". Cadastre o colaborador antes de vincular ativos."));
  }

  private Setor obterOuCriarSetor(String nome) {
    String nomeNormalizado = nome.trim();
    return setorRepository
        .findByNomeIgnoreCase(nomeNormalizado)
        .orElseGet(() -> setorRepository.save(Setor.builder().nome(nomeNormalizado).build()));
  }

  public ProcessarLoteResponse processarLote(CadastroLoteRequest request) {
    List<ItemLoteResultado> resultados = new ArrayList<>();
    if (request.fotos() == null || request.fotos().isEmpty()) {
      return new ProcessarLoteResponse(0, 0, 0, resultados);
    }

    // Matrícula inexistente invalida o lote inteiro (404), em vez de gerar uma falha por foto
    buscarColaborador(request.matricula());

    for (MultipartFile foto : request.fotos()) {
      if (foto == null || foto.isEmpty()) {
        resultados.add(new  ItemLoteResultado(false, null, "Foto vazia ou inválida"));
        continue;
      }
      try {
        // Em lote cada item será independente
        CadastroItemRequest itemRequest =
            new CadastroItemRequest(
                request.matricula(),
                request.setorAtivo(),
                request.tipoEquipamento(),
                List.of(foto));
        ItemInventarioResponse payload = processarItem(itemRequest);
        resultados.add(new ItemLoteResultado(true, payload, null ));
      } catch (Exception e) {
        log.error("Erro ao processar foto individual do lote: {}", foto.getOriginalFilename(), e);
        resultados.add(new ItemLoteResultado(
                false,
                null,
                "Falha ao processar" + foto.getOriginalFilename() + ": " + e.getMessage()
        ));
      }
    }
    int total = resultados.size();
    int sucesso = (int) resultados.stream().filter(ItemLoteResultado::ok).count();
    int falha = total - sucesso;

    return new ProcessarLoteResponse(total, sucesso, falha, resultados);
  }

  // Colunas da planilha afetadas por cada campo alterado na importação
  private static Set<Integer> colunasAlteradas(String campos) {
    Set<Integer> colunas = new HashSet<>();
    if (campos == null) return colunas;
    for (String campo : campos.split(",")) {
      switch (campo.trim()) {
        case "MATRÍCULA" -> colunas.addAll(List.of(0, 1, 2)); // matrícula, nome e cargo do dono
        case "SETOR" -> colunas.add(3);
        case "STATUS" -> colunas.add(16);
        default -> {}
      }
    }
    return colunas;
  }

  public byte[] exportarExcel(Long cicloId) throws IOException {
    List<Ativo> ativos = ativoRepository.findByCicloId(cicloId);

    try (Workbook workbook = new XSSFWorkbook();
        ByteArrayOutputStream out = new ByteArrayOutputStream()) {
      Sheet sheet = workbook.createSheet("Inventário T3 SBCR");

      CellStyle headerStyle = workbook.createCellStyle();
      Font font = workbook.createFont();
      font.setBold(true);
      font.setColor(IndexedColors.WHITE.getIndex());
      headerStyle.setFont(font);
      headerStyle.setFillForegroundColor(IndexedColors.DARK_BLUE.getIndex());
      headerStyle.setFillPattern(FillPatternType.SOLID_FOREGROUND);

      // Destaque da importação: amarelo = alterado, laranja = novo
      CellStyle alteradoStyle = workbook.createCellStyle();
      alteradoStyle.setFillForegroundColor(IndexedColors.YELLOW.getIndex());
      alteradoStyle.setFillPattern(FillPatternType.SOLID_FOREGROUND);
      CellStyle novoStyle = workbook.createCellStyle();
      novoStyle.setFillForegroundColor(IndexedColors.LIGHT_ORANGE.getIndex());
      novoStyle.setFillPattern(FillPatternType.SOLID_FOREGROUND);

      CellStyle wrapStyle = workbook.createCellStyle();
      wrapStyle.setWrapText(true);

      String[] colunas = {
        "MATRÍCULA",
        "NOME",
        "CARGO",
        "SETOR",
        "EQUIPAMENTO",
        "FABRICANTE",
        "SERVICE TAG / S/N",
        "IMEI 1 CELULAR",
        "PATRIMÔNIO",
        "MODELO",
        "NÚMERO DE CHAMADO",
        "NÚMERO DE SÉRIE",
        "NOTA FISCAL ",
        "NOTA FISCAL se",
        "MAC ADDRESS",
        "LOCAL",
        "STATUS",
        "PRAZO",
        "RECEBIDO",
        "DEVOLUÇÃO",
        "EQ.CED?",
        "OBSERVAÇÃO",
        "LINHA CORPORATIVA",
        "PROCESSADOR",
      };

      Row headerRow = sheet.createRow(0);
      for (int i = 0; i < colunas.length; i++) {
        Cell cell = headerRow.createCell(i);
        cell.setCellValue(colunas[i]);
        cell.setCellStyle(headerStyle);
      }

      int rowIdx = 1;
      for (Ativo ativo : ativos) {
        Row row = sheet.createRow(rowIdx++);

        Colaborador colaborador = ativo.getColaborador();

        row.createCell(0)
            .setCellValue(
                colaborador != null && colaborador.getMatricula() != null
                    ? colaborador.getMatricula()
                    : "");
        row.createCell(1)
            .setCellValue(
                colaborador != null && colaborador.getNome() != null ? colaborador.getNome() : "");
        row.createCell(2)
            .setCellValue(
                colaborador != null && colaborador.getCargo() != null
                    ? colaborador.getCargo()
                    : "");
        row.createCell(3)
            .setCellValue(
                ativo.getSetor() != null && ativo.getSetor().getNome() != null
                    ? ativo.getSetor().getNome()
                    : "");
        row.createCell(4)
            .setCellValue(
                ativo.getTipoEquipamento() != null ? ativo.getTipoEquipamento().name() : "");
        row.createCell(5).setCellValue(ativo.getFabricante() != null ? ativo.getFabricante() : "");
        row.createCell(6)
            .setCellValue(ativo.getServiceTagSerial() != null ? ativo.getServiceTagSerial() : "");
        row.createCell(7).setCellValue(ativo.getImei1() != null ? ativo.getImei1() : "");
        row.createCell(8).setCellValue(ativo.getPatrimonio() != null ? ativo.getPatrimonio() : "");
        row.createCell(9).setCellValue(ativo.getModelo() != null ? ativo.getModelo() : "");
        row.createCell(10).setCellValue("N/A");
        row.createCell(11)
            .setCellValue(ativo.getNumeroSerie() != null ? ativo.getNumeroSerie() : "");
        row.createCell(12).setCellValue(ativo.getNotaFiscal() != null ? ativo.getNotaFiscal() : "");
        row.createCell(13)
            .setCellValue(ativo.getNotaFiscalSe() != null ? ativo.getNotaFiscalSe() : "");
        row.createCell(14).setCellValue(ativo.getMacAddress() != null ? ativo.getMacAddress() : "");
        row.createCell(15).setCellValue("SBCR");
        row.createCell(16).setCellValue(ativo.getStatus() != null ? ativo.getStatus() : "");
        row.createCell(17).setCellValue("PRAZO");
        row.createCell(18)
            .setCellValue(
                ativo.getRecebido() != null
                    ? ativo.getRecebido().format(DateTimeFormatter.ofPattern("dd/MM/yyyy"))
                    : "");
        row.createCell(19).setCellValue("N/A");
        row.createCell(20).setCellValue("N/A");
        row.createCell(21).setCellValue(ativo.getObservacao() != null ? ativo.getObservacao() : "");
        row.createCell(22)
            .setCellValue(ativo.getLinhaCorporativa() != null ? ativo.getLinhaCorporativa() : "");
        row.createCell(23)
            .setCellValue(ativo.getProcessador() != null ? ativo.getProcessador() : "");

        if ("NOVO".equals(ativo.getOrigemImportacao())) {
          for (Cell cell : row) {
            cell.setCellStyle(novoStyle);
          }
        } else if ("ALTERADO".equals(ativo.getOrigemImportacao())) {
          // Só as colunas que mudaram (rastreabilidade); sem detalhe, pinta a linha toda
          Set<Integer> colunasAlteradas = colunasAlteradas(ativo.getCamposAlteradosImportacao());
          for (Cell cell : row) {
            if (colunasAlteradas.isEmpty() || colunasAlteradas.contains(cell.getColumnIndex())) {
              cell.setCellStyle(alteradoStyle);
            }
          }
        }
      }

      for (int i = 0; i < colunas.length; i++) {
        sheet.autoSizeColumn(i);
      }

      workbook.write(out);
      return out.toByteArray();
    }
  }
}
