package com.assistente.inventario.service;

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
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import lombok.RequiredArgsConstructor;
import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.DataFormatter;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.ss.usermodel.WorkbookFactory;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

/**
 * Importação em massa de ativos a partir da planilha do inventário (mesmos cabeçalhos da
 * exportação), sem fotos, para um ciclo escolhido.
 */
@Service
@RequiredArgsConstructor
public class ImportacaoPlanilhaService {

  static final List<String> CABECALHOS =
      List.of(
          "MATRÍCULA", "NOME", "CARGO", "SETOR", "EQUIPAMENTO", "FABRICANTE",
          "SERVICE TAG / S/N", "IMEI 1 CELULAR", "PATRIMÔNIO", "MODELO", "NÚMERO DE SÉRIE",
          "MAC ADDRESS", "LINHA CORPORATIVA", "PROCESSADOR", "STATUS", "OBSERVAÇÃO");

  private static final int TAMANHO_PATRIMONIO = 6;
  private static final String STATUS_PADRAO = "EM_USO";
  private static final String TIPO_AR_CONDICIONADO = "AR_CONDICIONADO";

  private final CicloInventarioRepository cicloRepository;
  private final AtivoRepository ativoRepository;
  private final ColaboradorRepository colaboradorRepository;
  private final SetorRepository setorRepository;

  public byte[] gerarModelo() throws IOException {
    try (XSSFWorkbook wb = new XSSFWorkbook(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
      Sheet sheet = wb.createSheet("Inventário");
      Row header = sheet.createRow(0);
      for (int i = 0; i < CABECALHOS.size(); i++) {
        header.createCell(i).setCellValue(CABECALHOS.get(i));
      }
      wb.write(out);
      return out.toByteArray();
    }
  }

  @Transactional
  public ImportacaoResponse importar(MultipartFile arquivo, Long cicloId, boolean simular)
      throws IOException {
    CicloInventario ciclo =
        cicloRepository
            .findById(cicloId)
            .orElseThrow(
                () -> new RecursoNaoEncontradoException("Ciclo não encontrado: " + cicloId));
    if (arquivo == null || arquivo.isEmpty()) {
      throw new IllegalArgumentException("Envie uma planilha .xls ou .xlsx.");
    }

    List<LinhaLida> linhas = lerPlanilha(arquivo);
    Indices indices = Indices.de(ativoRepository.findByCicloId(ciclo.getId()));
    Contexto contexto = new Contexto(simular);
    List<LinhaImportacao> resultados = new ArrayList<>();

    for (LinhaLida linha : linhas) {
      try {
        resultados.add(processar(linha, ciclo, indices, contexto));
      } catch (IllegalArgumentException e) {
        resultados.add(new LinhaImportacao(linha.numero(), "ERRO", e.getMessage(), null));
      }
    }
    return resumir(simular, ciclo, resultados);
  }

  private LinhaImportacao processar(LinhaLida linha, CicloInventario ciclo, Indices indices, Contexto ctx) {
    String matricula = linha.get("MATRÍCULA");
    if (matricula.isEmpty()) {
      throw new IllegalArgumentException("MATRÍCULA em branco.");
    }
    TipoEquipamento tipo = resolverTipo(linha.get("EQUIPAMENTO"));

    String patraw = linha.get("PATRIMÔNIO");
    String patChave = patraw.isEmpty() ? null : chavePatrimonio(patraw);
    String serialChave = chaveTexto(linha.get("SERVICE TAG / S/N"));
    String imeiChave = chaveTexto(linha.get("IMEI 1 CELULAR"));
    boolean semIdentificador = patChave == null && serialChave == null && imeiChave == null;

    // Sem identificador, a chave é o número OBS da linha: reimportar a mesma planilha reconhece as linhas
    int obsNumero = semIdentificador ? ++ctx.sequenciaSemIdentificador : 0;
    String obsChave = semIdentificador ? "OBS: " + obsNumero : null;

    Ativo existente =
        semIdentificador
            ? indices.encontrarObs(obsChave)
            : indices.encontrar(patChave, serialChave, imeiChave);
    if (existente != null) {
      String motivo = indices.daPlanilha(existente) ? "repetido na planilha" : "já existe no ciclo";
      return new LinhaImportacao(linha.numero(), "JA_EXISTE", motivo, existente.getId());
    }

    Colaborador colaborador = resolverColaborador(linha, matricula, ctx);
    Setor setor = resolverSetor(linha.get("SETOR"), ctx.simular);

    String observacao = linha.get("OBSERVAÇÃO").isEmpty() ? null : linha.get("OBSERVAÇÃO");
    String mensagem = null;
    if (semIdentificador) {
      observacao = obsChave + (observacao == null ? "" : " - " + observacao);
      mensagem = "Sem patrimônio, serial ou IMEI: marcado como OBS " + obsNumero;
    }

    Ativo ativo =
        Ativo.builder()
            .ciclo(ciclo)
            .colaborador(colaborador)
            .setor(setor)
            .tipoEquipamento(tipo)
            .fabricante(vazioParaNulo(linha.get("FABRICANTE")))
            .modelo(vazioParaNulo(linha.get("MODELO")))
            .patrimonio(patChave == null ? null : gravarPatrimonio(patraw))
            .serviceTagSerial(vazioParaNulo(linha.get("SERVICE TAG / S/N").toUpperCase()))
            .imei1(vazioParaNulo(linha.get("IMEI 1 CELULAR")))
            .numeroSerie(vazioParaNulo(linha.get("NÚMERO DE SÉRIE")))
            .macAddress(vazioParaNulo(linha.get("MAC ADDRESS")))
            .linhaCorporativa(vazioParaNulo(linha.get("LINHA CORPORATIVA")))
            .processador(vazioParaNulo(linha.get("PROCESSADOR")))
            .observacao(observacao)
            .status(normalizarStatus(linha.get("STATUS")))
            .temFoto(false)
            .build();

    if (!ctx.simular) {
      ativo = ativoRepository.save(ativo);
    }
    indices.adicionar(ativo, patChave, serialChave, imeiChave, obsChave);
    return new LinhaImportacao(
        linha.numero(), "CRIADO", mensagem, ctx.simular ? null : ativo.getId());
  }

  private Colaborador resolverColaborador(LinhaLida linha, String matricula, Contexto ctx) {
    String nome = linha.get("NOME");
    Colaborador existente = ctx.criados.get(matricula);
    if (existente == null) {
      existente = colaboradorRepository.findByMatricula(matricula).orElse(null);
    }
    if (existente != null) {
      if (!nome.isEmpty() && existente.getNome() != null && !existente.getNome().equalsIgnoreCase(nome)) {
        throw new IllegalArgumentException(
            "Matrícula " + matricula + " está cadastrada como '" + existente.getNome()
                + "', mas a planilha traz '" + nome + "'.");
      }
      return existente;
    }

    String cargo = linha.get("CARGO");
    if (nome.isEmpty() || cargo.isEmpty()) {
      throw new IllegalArgumentException(
          "Colaborador novo (matrícula " + matricula + ") exige NOME e CARGO.");
    }
    if (colaboradorRepository.findByNomeIgnoreCase(nome).isPresent()) {
      throw new IllegalArgumentException(
          "O nome '" + nome + "' já está cadastrado com outra matrícula.");
    }
    Colaborador novo =
        Colaborador.builder()
            .matricula(matricula)
            .nome(nome)
            .cargo(cargo)
            .setor(vazioParaNulo(linha.get("SETOR")))
            .build();
    if (!ctx.simular) {
      novo = colaboradorRepository.save(novo);
    }
    ctx.criados.put(matricula, novo);
    return novo;
  }

  private Setor resolverSetor(String nome, boolean simular) {
    if (nome == null || nome.isBlank()) {
      return null;
    }
    String nomeNormalizado = nome.trim();
    if (simular) {
      return setorRepository.findByNomeIgnoreCase(nomeNormalizado).orElse(null);
    }
    return setorRepository
        .findByNomeIgnoreCase(nomeNormalizado)
        .orElseGet(() -> setorRepository.save(Setor.builder().nome(nomeNormalizado).build()));
  }

  // Tipos: aceita sem acento, com espaço no lugar de "_" e com "AR CONDICIONADO" (alias)
  static TipoEquipamento resolverTipo(String valor) {
    if (valor == null || valor.isBlank()) {
      throw new IllegalArgumentException("EQUIPAMENTO em branco.");
    }
    String chave = chaveTexto(semAcento(valor).replaceAll("\\s+", "_"));
    if (TIPO_AR_CONDICIONADO.equals(chave)) {
      return TipoEquipamento.CONDICIONADOR_DE_AR;
    }
    try {
      return TipoEquipamento.valueOf(chave);
    } catch (IllegalArgumentException e) {
      throw new IllegalArgumentException("EQUIPAMENTO '" + valor.trim() + "' não reconhecido.");
    }
  }

  // Status da planilha: "EM USO" -> EM_USO, "EM ESTOQUE" -> EM_ESTOQUE; vazio -> EM_USO
  static String normalizarStatus(String valor) {
    if (valor == null || valor.isBlank()) {
      return STATUS_PADRAO;
    }
    return semAcento(valor).trim().toUpperCase().replaceAll("\\s+", "_");
  }

  // A planilha perdeu zeros à esquerda: patrimônio numérico é gravado com 6 dígitos
  static String gravarPatrimonio(String raw) {
    String valor = raw.trim();
    if (valor.matches("\\d+") && valor.length() < TAMANHO_PATRIMONIO) {
      return "0".repeat(TAMANHO_PATRIMONIO - valor.length()) + valor;
    }
    return valor;
  }

  // Chave de comparação: ignora zeros à esquerda em patrimônios numéricos
  static String chavePatrimonio(String raw) {
    String valor = raw.trim();
    if (valor.matches("\\d+")) {
      return valor.replaceFirst("^0+(?=\\d)", "");
    }
    return valor.toUpperCase();
  }

  private static String chaveTexto(String valor) {
    if (valor == null || valor.isBlank()) {
      return null;
    }
    return valor.trim().toUpperCase();
  }

  // "OBS: 3 - PC BAUMER" -> "OBS: 3"
  static String chaveObs(String observacao) {
    if (observacao == null || !observacao.startsWith("OBS: ")) {
      return null;
    }
    int fim = observacao.indexOf(" - ");
    return fim < 0 ? observacao : observacao.substring(0, fim);
  }

  private static String vazioParaNulo(String valor) {
    return valor == null || valor.isBlank() ? null : valor.trim();
  }

  static String semAcento(String texto) {
    return Normalizer.normalize(texto, Normalizer.Form.NFD).replaceAll("\\p{M}", "");
  }

  private List<LinhaLida> lerPlanilha(MultipartFile arquivo) throws IOException {
    DataFormatter formato = new DataFormatter();
    try (Workbook wb = WorkbookFactory.create(arquivo.getInputStream())) {
      Sheet sheet = wb.getSheetAt(0);
      Row cabecalho = sheet.getRow(sheet.getFirstRowNum());
      if (cabecalho == null) {
        throw new IllegalArgumentException("A planilha está vazia.");
      }
      Map<String, Integer> colunas = new HashMap<>();
      for (Cell cell : cabecalho) {
        colunas.put(normalizarCabecalho(formato.formatCellValue(cell)), cell.getColumnIndex());
      }
      if (!colunas.containsKey(normalizarCabecalho("EQUIPAMENTO"))
          || !colunas.containsKey(normalizarCabecalho("MATRÍCULA"))) {
        throw new IllegalArgumentException("Cabeçalhos MATRÍCULA e EQUIPAMENTO são obrigatórios.");
      }

      List<LinhaLida> linhas = new ArrayList<>();
      for (int i = sheet.getFirstRowNum() + 1; i <= sheet.getLastRowNum(); i++) {
        Row row = sheet.getRow(i);
        if (row == null) continue;
        Map<String, String> valores = new HashMap<>();
        for (Map.Entry<String, Integer> col : colunas.entrySet()) {
          Cell cell = row.getCell(col.getValue());
          valores.put(col.getKey(), cell == null ? "" : formato.formatCellValue(cell).trim());
        }
        if (valores.values().stream().allMatch(String::isEmpty)) continue;
        linhas.add(new LinhaLida(i + 1, valores));
      }
      return linhas;
    }
  }

  private static String normalizarCabecalho(String texto) {
    return semAcento(texto).trim().replaceAll("\\s+", " ").toUpperCase();
  }

  private ImportacaoResponse resumir(boolean simular, CicloInventario ciclo, List<LinhaImportacao> linhas) {
    int criados = (int) linhas.stream().filter(l -> "CRIADO".equals(l.status())).count();
    int jaExistem = (int) linhas.stream().filter(l -> "JA_EXISTE".equals(l.status())).count();
    int erros = (int) linhas.stream().filter(l -> "ERRO".equals(l.status())).count();
    return new ImportacaoResponse(simular, ciclo.getId(), linhas.size(), criados, jaExistem, erros, linhas);
  }

  private record LinhaLida(int numero, Map<String, String> valores) {
    String get(String cabecalho) {
      return valores.getOrDefault(normalizarCabecalho(cabecalho), "");
    }
  }

  private static final class Contexto {
    final boolean simular;
    final Map<String, Colaborador> criados = new HashMap<>();
    int sequenciaSemIdentificador;

    Contexto(boolean simular) {
      this.simular = simular;
    }
  }

  // Índices da base do ciclo e das linhas já aceitas nesta importação
  static final class Indices {
    private final Map<String, Ativo> porPatrimonio = new HashMap<>();
    private final Map<String, Ativo> porSerial = new HashMap<>();
    private final Map<String, Ativo> porImei = new HashMap<>();
    private final Map<String, Ativo> porObs = new HashMap<>();
    private final Set<Ativo> daPlanilha = new HashSet<>();

    static Indices de(List<Ativo> ativos) {
      Indices idx = new Indices();
      for (Ativo a : ativos) {
        idx.indexar(a,
            a.getPatrimonio() == null ? null : chavePatrimonio(a.getPatrimonio()),
            chaveTexto(a.getServiceTagSerial()),
            chaveTexto(a.getImei1()),
            chaveObs(a.getObservacao()));
      }
      return idx;
    }

    Ativo encontrar(String patChave, String serialChave, String imeiChave) {
      Ativo a = patChave == null ? null : porPatrimonio.get(patChave);
      if (a == null && serialChave != null) a = porSerial.get(serialChave);
      if (a == null && imeiChave != null) a = porImei.get(imeiChave);
      return a;
    }

    Ativo encontrarObs(String obsChave) {
      return porObs.get(obsChave);
    }

    boolean daPlanilha(Ativo a) {
      return daPlanilha.contains(a);
    }

    void adicionar(Ativo a, String patChave, String serialChave, String imeiChave, String obsChave) {
      indexar(a, patChave, serialChave, imeiChave, obsChave);
      daPlanilha.add(a);
    }

    private void indexar(Ativo a, String patChave, String serialChave, String imeiChave, String obsChave) {
      if (patChave != null) porPatrimonio.putIfAbsent(patChave, a);
      if (serialChave != null) porSerial.putIfAbsent(serialChave, a);
      if (imeiChave != null) porImei.putIfAbsent(imeiChave, a);
      if (obsChave != null) porObs.putIfAbsent(obsChave, a);
    }
  }
}
