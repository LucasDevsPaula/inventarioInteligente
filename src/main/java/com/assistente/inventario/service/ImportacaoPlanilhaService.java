package com.assistente.inventario.service;

import com.assistente.inventario.dto.AusenteImportacao;
import com.assistente.inventario.dto.ImportacaoResponse;
import com.assistente.inventario.dto.LinhaImportacao;
import com.assistente.inventario.errors.ConflitoException;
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
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.text.Normalizer;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.time.format.ResolverStyle;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.CellType;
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
 * Importa a planilha do inventário para um ciclo novo (vazio), comparando cada linha com o ciclo
 * imediatamente anterior:
 *
 * <ul>
 *   <li>item novo, ou sem foto no ciclo anterior: entra com tem_foto=false (precisa de foto);
 *   <li>item com diferença na planilha: copiado com as diferenças aplicadas e tem_foto=false;
 *   <li>item idêntico e com foto: copiado com tem_foto=true e com os registros de foto;
 *   <li>item do ciclo anterior ausente da planilha: não é copiado, só listado.
 * </ul>
 */
@Service
@RequiredArgsConstructor
public class ImportacaoPlanilhaService {

  static final List<String> CABECALHOS =
      List.of(
          "MATRÍCULA", "NOME", "CARGO", "SETOR", "EQUIPAMENTO", "FABRICANTE",
          "SERVICE TAG / S/N", "IMEI 1 CELULAR", "PATRIMÔNIO", "MODELO", "NÚMERO DE SÉRIE",
          "MAC ADDRESS", "LINHA CORPORATIVA", "PROCESSADOR", "STATUS", "NOTA FISCAL",
          "NOTA FISCAL SE", "RECEBIDO", "OBSERVAÇÃO");

  private static final String COLUNA_RECEBIDO = "RECEBIDO";
  private static final int TAMANHO_PATRIMONIO = 6;
  private static final String STATUS_PADRAO = "EM_USO";
  private static final String TIPO_AR_CONDICIONADO = "AR_CONDICIONADO";

  private final CicloInventarioRepository cicloRepository;
  private final AtivoRepository ativoRepository;
  private final ColaboradorRepository colaboradorRepository;
  private final SetorRepository setorRepository;
  private final RegistroInventarioRepository registroRepository;

  public byte[] gerarModelo() throws IOException {
    try (XSSFWorkbook wb = new XSSFWorkbook();
        ByteArrayOutputStream out = new ByteArrayOutputStream()) {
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
  public ImportacaoResponse importar(
      MultipartFile arquivo, Long cicloId, Long cicloOrigemId, boolean simular)
      throws IOException {
    CicloInventario destino =
        cicloRepository
            .findById(cicloId)
            .orElseThrow(
                () -> new RecursoNaoEncontradoException("Ciclo não encontrado: " + cicloId));
    if (arquivo == null || arquivo.isEmpty()) {
      throw new IllegalArgumentException("Envie uma planilha .xls ou .xlsx.");
    }
    if (!ativoRepository.findByCicloId(destino.getId()).isEmpty()) {
      throw new ConflitoException(
          "O ciclo " + destino.getId() + " já possui ativos; importe em um ciclo vazio.");
    }

    // Sem cicloOrigemId, compara com o ciclo imediatamente anterior ao destino
    CicloInventario origem;
    if (cicloOrigemId != null) {
      if (cicloOrigemId.equals(destino.getId())) {
        throw new IllegalArgumentException("O ciclo de origem deve ser diferente do destino.");
      }
      origem =
          cicloRepository
              .findById(cicloOrigemId)
              .orElseThrow(
                  () ->
                      new RecursoNaoEncontradoException(
                          "Ciclo de origem não encontrado: " + cicloOrigemId));
    } else {
      origem = cicloRepository.findTopByIdLessThanOrderByIdDesc(destino.getId()).orElse(null);
    }
    List<Ativo> ativosOrigem =
        origem == null ? List.of() : ativoRepository.findByCicloId(origem.getId());

    List<LinhaLida> linhas = lerPlanilha(arquivo);
    Indices indices = Indices.de(ativosOrigem);
    Contexto contexto = new Contexto(simular);
    List<LinhaImportacao> resultados = new ArrayList<>();

    for (LinhaLida linha : linhas) {
      try {
        resultados.add(processar(linha, destino, indices, contexto));
      } catch (IllegalArgumentException | RecursoNaoEncontradoException e) {
        resultados.add(
            new LinhaImportacao(linha.numero(), "ERRO", e.getMessage(), null, false, List.of()));
      }
    }

    List<AusenteImportacao> ausentes =
        ativosOrigem.stream()
            .filter(a -> !contexto.encontrados.contains(a))
            .map(
                a ->
                    new AusenteImportacao(
                        a.getId(),
                        a.getTipoEquipamento() == null ? null : a.getTipoEquipamento().name(),
                        a.getPatrimonio(),
                        a.getServiceTagSerial()))
            .toList();
    return resumir(simular, destino, origem, resultados, ausentes);
  }

  private LinhaImportacao processar(
      LinhaLida linha, CicloInventario destino, Indices indices, Contexto ctx) {
    String patRaw = linha.get("PATRIMÔNIO");
    String patChave = patRaw.isEmpty() ? null : chavePatrimonio(patRaw);
    String serialChave = chaveTexto(linha.get("SERVICE TAG / S/N"));
    String imeiChave = chaveTexto(linha.get("IMEI 1 CELULAR"));
    String numSerieChave = chaveTexto(linha.get("NÚMERO DE SÉRIE"));

    Set<Ativo> candidatos = indices.encontrar(patChave, serialChave, imeiChave, numSerieChave);
    if (candidatos.size() > 1) {
      throw new IllegalArgumentException(
          "Mais de um ativo do ciclo anterior coincide com a linha (ids "
              + candidatos.stream().map(a -> String.valueOf(a.getId())).toList()
              + ").");
    }
    if (candidatos.isEmpty()) {
      return criarNovo(
          linha, destino, indices, ctx, patRaw, patChave, serialChave, imeiChave, numSerieChave);
    }

    Ativo origem = candidatos.iterator().next();
    if (!ctx.encontrados.add(origem)) {
      throw new IllegalArgumentException(
          "Ativo " + origem.getId() + " do ciclo anterior repetido na planilha.");
    }
    return copiarExistente(linha, destino, origem, ctx);
  }

  // Linha sem correspondência no ciclo anterior: item novo, sem foto
  private LinhaImportacao criarNovo(
      LinhaLida linha,
      CicloInventario destino,
      Indices indices,
      Contexto ctx,
      String patRaw,
      String patChave,
      String serialChave,
      String imeiChave,
      String numSerieChave) {
    String matricula = linha.get("MATRÍCULA");
    if (matricula.isEmpty()) {
      throw new IllegalArgumentException("MATRÍCULA em branco.");
    }
    TipoEquipamento tipo = resolverTipo(linha.get("EQUIPAMENTO"));
    Colaborador colaborador = resolverColaborador(matricula, linha.get("NOME"));

    // Identificadores únicos: patrimônio, service tag/S/N, IMEI e número de série.
    // Sem nenhum deles, o service tag recebe EQUIPAMENTO_SEM_ID_n (n livre no ciclo anterior)
    String idSemId = null;
    if (patChave == null
        && serialChave == null
        && imeiChave == null
        && numSerieChave == null) {
      do {
        idSemId = "EQUIPAMENTO_SEM_ID_" + ++ctx.sequenciaSemIdentificador;
      } while (indices.temSerial(idSemId));
      serialChave = idSemId;
    }
    List<String> chaves = new ArrayList<>();
    if (patChave != null) chaves.add("P:" + patChave);
    if (serialChave != null) chaves.add("S:" + serialChave);
    if (imeiChave != null) chaves.add("I:" + imeiChave);
    if (numSerieChave != null) chaves.add("N:" + numSerieChave);
    if (chaves.stream().anyMatch(ctx.chavesNovas::contains)) {
      throw new IllegalArgumentException("Item novo repetido na planilha.");
    }
    ctx.chavesNovas.addAll(chaves);
    LocalDate recebido = parseData(linha.get("RECEBIDO"));
    Setor setor = resolverSetor(linha.get("SETOR"), ctx.simular);

    Ativo ativo =
        Ativo.builder()
            .ciclo(destino)
            .colaborador(colaborador)
            .setor(setor)
            .tipoEquipamento(tipo)
            .fabricante(vazioParaNulo(linha.get("FABRICANTE")))
            .modelo(vazioParaNulo(linha.get("MODELO")))
            .patrimonio(patChave == null ? null : gravarPatrimonio(patRaw))
            .serviceTagSerial(idSemId != null ? idSemId : serialChave)
            .imei1(vazioParaNulo(linha.get("IMEI 1 CELULAR")))
            .numeroSerie(vazioParaNulo(linha.get("NÚMERO DE SÉRIE")))
            .macAddress(vazioParaNulo(linha.get("MAC ADDRESS")))
            .linhaCorporativa(vazioParaNulo(linha.get("LINHA CORPORATIVA")))
            .processador(vazioParaNulo(linha.get("PROCESSADOR")))
            .status(normalizarStatus(linha.get("STATUS")))
            .notaFiscal(textoOuNulo(linha.get("NOTA FISCAL")))
            .notaFiscalSe(textoOuNulo(linha.get("NOTA FISCAL SE")))
            .recebido(recebido)
            .observacao(textoOuNulo(linha.get("OBSERVAÇÃO")))
            .temFoto(false)
            .origemImportacao("NOVO")
            .build();
    if (!ctx.simular) {
      ativo = ativoRepository.save(ativo);
    }
    String mensagem =
        idSemId != null
            ? "Item novo; sem patrimônio, serial ou IMEI: service tag " + idSemId
            : "Item novo, não existe no ciclo anterior.";
    return new LinhaImportacao(
        linha.numero(), "CRIADO", mensagem, ctx.simular ? null : ativo.getId(), true, List.of());
  }

  // Linha com correspondência: copia o ativo do ciclo anterior aplicando as diferenças da planilha
  private LinhaImportacao copiarExistente(
      LinhaLida linha, CicloInventario destino, Ativo origem, Contexto ctx) {
    Ativo novo =
        Ativo.builder()
            .ciclo(destino)
            .colaborador(origem.getColaborador())
            .setor(origem.getSetor())
            .tipoEquipamento(origem.getTipoEquipamento())
            .fabricante(origem.getFabricante())
            .modelo(origem.getModelo())
            .patrimonio(origem.getPatrimonio())
            .serviceTagSerial(origem.getServiceTagSerial())
            .numeroSerie(origem.getNumeroSerie())
            .imei1(origem.getImei1())
            .macAddress(origem.getMacAddress())
            .linhaCorporativa(origem.getLinhaCorporativa())
            .processador(origem.getProcessador())
            .status(origem.getStatus())
            .notaFiscal(origem.getNotaFiscal())
            .notaFiscalSe(origem.getNotaFiscalSe())
            .recebido(origem.getRecebido())
            .observacao(origem.getObservacao())
            .build();

    // Só conta como diferença célula preenchida e diferente; vazia mantém o valor anterior
    // campos: o que exige nova foto (MATRÍCULA, SETOR); ajustes: demais colunas, só atualizam o dado
    List<String> campos = new ArrayList<>();
    List<String> ajustes = new ArrayList<>();
    String matricula = linha.get("MATRÍCULA");
    Colaborador atual = origem.getColaborador();
    if (!matricula.isEmpty()
        && (atual == null || !matricula.equalsIgnoreCase(atual.getMatricula()))) {
      novo.setColaborador(resolverColaborador(matricula, linha.get("NOME")));
      campos.add(diff("MATRÍCULA", atual == null ? null : atual.getMatricula(), matricula));
    }
    String tipoRaw = linha.get("EQUIPAMENTO");
    if (!tipoRaw.isEmpty()) {
      TipoEquipamento tipo = resolverTipo(tipoRaw);
      if (tipo != origem.getTipoEquipamento()) {
        novo.setTipoEquipamento(tipo);
        ajustes.add(
            diff(
                "EQUIPAMENTO",
                origem.getTipoEquipamento() == null ? null : origem.getTipoEquipamento().name(),
                tipo.name()));
      }
    }
    String setorNome = vazioParaNulo(linha.get("SETOR"));
    String setorAtual = origem.getSetor() == null ? null : origem.getSetor().getNome();
    if (diferente(setorNome, setorAtual)) {
      novo.setSetor(resolverSetor(setorNome, ctx.simular));
      campos.add(diff("SETOR", setorAtual, setorNome));
    }
    String patRaw = linha.get("PATRIMÔNIO");
    if (!patRaw.isEmpty()
        && (origem.getPatrimonio() == null
            || !chavePatrimonio(patRaw).equals(chavePatrimonio(origem.getPatrimonio())))) {
      novo.setPatrimonio(gravarPatrimonio(patRaw));
      ajustes.add(diff("PATRIMÔNIO", origem.getPatrimonio(), patRaw));
    }
    String serial = chaveTexto(linha.get("SERVICE TAG / S/N"));
    if (diferente(serial, origem.getServiceTagSerial())) {
      novo.setServiceTagSerial(serial);
      ajustes.add(diff("SERVICE TAG / S/N", origem.getServiceTagSerial(), serial));
    }
    if (mudou(linha.get("IMEI 1 CELULAR"), origem.getImei1())) {
      novo.setImei1(linha.get("IMEI 1 CELULAR"));
      ajustes.add(diff("IMEI 1 CELULAR", origem.getImei1(), linha.get("IMEI 1 CELULAR")));
    }
    if (mudou(linha.get("FABRICANTE"), origem.getFabricante())) {
      novo.setFabricante(linha.get("FABRICANTE"));
      ajustes.add(diff("FABRICANTE", origem.getFabricante(), linha.get("FABRICANTE")));
    }
    if (mudou(linha.get("MODELO"), origem.getModelo())) {
      novo.setModelo(linha.get("MODELO"));
      ajustes.add(diff("MODELO", origem.getModelo(), linha.get("MODELO")));
    }
    if (mudou(linha.get("NÚMERO DE SÉRIE"), origem.getNumeroSerie())) {
      novo.setNumeroSerie(linha.get("NÚMERO DE SÉRIE"));
      ajustes.add(diff("NÚMERO DE SÉRIE", origem.getNumeroSerie(), linha.get("NÚMERO DE SÉRIE")));
    }
    if (mudou(linha.get("MAC ADDRESS"), origem.getMacAddress())) {
      novo.setMacAddress(linha.get("MAC ADDRESS"));
      ajustes.add(diff("MAC ADDRESS", origem.getMacAddress(), linha.get("MAC ADDRESS")));
    }
    if (mudou(linha.get("LINHA CORPORATIVA"), origem.getLinhaCorporativa())) {
      novo.setLinhaCorporativa(linha.get("LINHA CORPORATIVA"));
      ajustes.add(diff("LINHA CORPORATIVA", origem.getLinhaCorporativa(), linha.get("LINHA CORPORATIVA")));
    }
    if (mudou(linha.get("PROCESSADOR"), origem.getProcessador())) {
      novo.setProcessador(linha.get("PROCESSADOR"));
      ajustes.add(diff("PROCESSADOR", origem.getProcessador(), linha.get("PROCESSADOR")));
    }
    if (diferente(linha.get("NOTA FISCAL"), origem.getNotaFiscal())) {
      novo.setNotaFiscal(linha.get("NOTA FISCAL"));
      ajustes.add(diff("NOTA FISCAL", origem.getNotaFiscal(), linha.get("NOTA FISCAL")));
    }
    if (diferente(linha.get("NOTA FISCAL SE"), origem.getNotaFiscalSe())) {
      novo.setNotaFiscalSe(linha.get("NOTA FISCAL SE"));
      ajustes.add(diff("NOTA FISCAL SE", origem.getNotaFiscalSe(), linha.get("NOTA FISCAL SE")));
    }
    LocalDate recebido = parseData(linha.get("RECEBIDO"));
    if (recebido != null && !recebido.equals(origem.getRecebido())) {
      novo.setRecebido(recebido);
      ajustes.add(diff("RECEBIDO", formatarData(origem.getRecebido()), formatarData(recebido)));
    }
    if (diferente(linha.get("OBSERVAÇÃO"), origem.getObservacao())) {
      novo.setObservacao(linha.get("OBSERVAÇÃO"));
      ajustes.add(diff("OBSERVAÇÃO", origem.getObservacao(), linha.get("OBSERVAÇÃO")));
    }
    if (!linha.get("STATUS").isEmpty()) {
      String status = normalizarStatus(linha.get("STATUS"));
      if (!status.equalsIgnoreCase(origem.getStatus())) {
        novo.setStatus(status);
        ajustes.add(diff("STATUS", origem.getStatus(), status));
      }
    }

    boolean tinhaFoto = Boolean.TRUE.equals(origem.getTemFoto());
    boolean alterado = !campos.isEmpty();
    boolean mantemFoto = tinhaFoto && !alterado;
    novo.setTemFoto(mantemFoto);
    novo.setOrigemImportacao(alterado ? "ALTERADO" : null);
    novo.setCamposAlteradosImportacao(
        alterado
            ? campos.stream().map(c -> c.substring(0, c.indexOf(':'))).collect(Collectors.joining(","))
            : null);

    if (!ctx.simular) {
      novo = ativoRepository.save(novo);
      if (mantemFoto) {
        copiarFotos(origem, novo);
      }
    }
    Long id = ctx.simular ? null : novo.getId();
    if (alterado) {
      return new LinhaImportacao(
          linha.numero(),
          "ATUALIZADO",
          "Mudou matrícula ou setor; tirar nova foto.",
          id,
          true,
          campos,
          ajustes);
    }
    if (!tinhaFoto) {
      return new LinhaImportacao(
          linha.numero(),
          "SEM_FOTO_ANTERIOR",
          "Sem foto no ciclo anterior; tirar foto.",
          id,
          true,
          List.of(),
          ajustes);
    }
    return new LinhaImportacao(
        linha.numero(),
        "INALTERADO",
        ajustes.isEmpty()
            ? "Igual ao ciclo anterior."
            : "Mesmo dono e setor; dados complementares atualizados.",
        id,
        false,
        List.of(),
        ajustes);
  }

  // Cópias dos registros apontam para os mesmos arquivos em disco
  private void copiarFotos(Ativo origem, Ativo novo) {
    List<RegistroInventario> copias =
        registroRepository.findByAtivoIdOrderByCriadoEmDesc(origem.getId()).stream()
            .map(
                r ->
                    RegistroInventario.builder()
                        .ativo(novo)
                        .nomeArquivoOriginal(r.getNomeArquivoOriginal())
                        .nomeArquivoRenomeado(r.getNomeArquivoRenomeado())
                        .caminhoFoto(r.getCaminhoFoto())
                        .Localizacao(r.getLocalizacao())
                        .build())
            .toList();
    if (!copias.isEmpty()) {
      registroRepository.saveAll(copias);
    }
  }

  // Colaborador precisa existir (nunca é criado pela importação)
  private Colaborador resolverColaborador(String matricula, String nome) {
    Colaborador colaborador =
        colaboradorRepository
            .findByMatricula(matricula)
            .orElseThrow(
                () ->
                    new RecursoNaoEncontradoException(
                        "Colaborador com matrícula " + matricula + " não cadastrado."));
    if (!nome.isEmpty()
        && colaborador.getNome() != null
        && !colaborador.getNome().equalsIgnoreCase(nome)) {
      throw new IllegalArgumentException(
          "Matrícula " + matricula + " está cadastrada como '" + colaborador.getNome()
              + "', mas a planilha traz '" + nome + "'.");
    }
    return colaborador;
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

  private static boolean mudou(String planilha, String atual) {
    return diferente(planilha, atual);
  }

  // Placeholders comuns de "sem dado" na planilha equivalem a célula vazia
  private static final Set<String> VAZIOS = Set.of("N/A", "NA", "-", "--", "NULL", "NAO TEM", "S/N");

  // Texto de comparação: sem acento, maiúsculo, espaços colapsados; placeholder vira vazio
  static String comparavel(String valor) {
    if (valor == null) return "";
    String v = semAcento(valor).trim().replaceAll("\\s+", " ").toUpperCase();
    return VAZIOS.contains(v) ? "" : v;
  }

  // Diferença só quando a planilha traz valor e ele difere do atual (ignorando formatação)
  static boolean diferente(String planilha, String atual) {
    String novo = comparavel(planilha);
    return !novo.isEmpty() && !novo.equals(comparavel(atual));
  }

  private static String diff(String campo, String atual, String novo) {
    return campo + ": '" + (atual == null ? "" : atual) + "' → '" + (novo == null ? "" : novo) + "'";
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

  // Texto da planilha ou nulo quando vazio/placeholder (N/A, -, ...)
  private static String textoOuNulo(String valor) {
    return comparavel(valor).isEmpty() ? null : valor.trim();
  }

  static String formatarData(LocalDate data) {
    return data == null ? null : data.format(DateTimeFormatter.ofPattern("dd/MM/yyyy"));
  }

  // Aceita ISO (yyyy-MM-dd), dd/MM/yyyy e MM/dd/yyyy; se os dois últimos forem válidos, vale dd/MM
  static LocalDate parseData(String valor) {
    String v = valor == null ? "" : valor.trim();
    if (comparavel(v).isEmpty()) {
      return null;
    }
    if (v.matches("\\d{4}-\\d{2}-\\d{2}")) {
      try {
        return LocalDate.parse(v);
      } catch (DateTimeParseException e) {
        throw new IllegalArgumentException("RECEBIDO '" + v + "' não é uma data válida.");
      }
    }
    LocalDate diaMes = tentarData(v, "d/M/uuuu");
    LocalDate mesDia = tentarData(v, "M/d/uuuu");
    if (diaMes != null) return diaMes;
    if (mesDia != null) return mesDia;
    throw new IllegalArgumentException("RECEBIDO '" + v + "' não é uma data válida.");
  }

  private static LocalDate tentarData(String valor, String padrao) {
    try {
      return LocalDate.parse(
          valor, DateTimeFormatter.ofPattern(padrao).withResolverStyle(ResolverStyle.STRICT));
    } catch (DateTimeParseException e) {
      return null;
    }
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
      if (!colunas.containsKey(normalizarCabecalho("EQUIPAMENTO"))) {
        throw new IllegalArgumentException("O cabeçalho EQUIPAMENTO é obrigatório.");
      }

      List<LinhaLida> linhas = new ArrayList<>();
      for (int i = sheet.getFirstRowNum() + 1; i <= sheet.getLastRowNum(); i++) {
        Row row = sheet.getRow(i);
        if (row == null) continue;
        Map<String, String> valores = new HashMap<>();
        for (Map.Entry<String, Integer> col : colunas.entrySet()) {
          Cell cell = row.getCell(col.getValue());
          String valor;
          if (cell == null) {
            valor = "";
          } else if (col.getKey().equals(COLUNA_RECEBIDO) && cell.getCellType() == CellType.NUMERIC) {
            // Data do Excel (número serial): vira ISO, independente do formato da célula
            valor = cell.getLocalDateTimeCellValue().toLocalDate().toString();
          } else {
            valor = formato.formatCellValue(cell).trim();
          }
          valores.put(col.getKey(), valor);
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

  private ImportacaoResponse resumir(
      boolean simular,
      CicloInventario destino,
      CicloInventario origem,
      List<LinhaImportacao> linhas,
      List<AusenteImportacao> ausentes) {
    int criados = contar(linhas, "CRIADO");
    int semFotoAnterior = contar(linhas, "SEM_FOTO_ANTERIOR");
    int atualizados = contar(linhas, "ATUALIZADO");
    int inalterados = contar(linhas, "INALTERADO");
    int erros = contar(linhas, "ERRO");
    int precisamFoto = (int) linhas.stream().filter(LinhaImportacao::precisaFoto).count();
    Map<String, Integer> diferencasPorCampo = new java.util.TreeMap<>();
    linhas.forEach(
        l ->
            l.camposAlterados()
                .forEach(c -> diferencasPorCampo.merge(c.substring(0, c.indexOf(':')), 1, Integer::sum)));
    Map<String, Integer> ajustesPorCampo = new java.util.TreeMap<>();
    linhas.forEach(
        l ->
            l.ajustes()
                .forEach(c -> ajustesPorCampo.merge(c.substring(0, c.indexOf(':')), 1, Integer::sum)));
    int dadosAjustados = (int) linhas.stream().filter(l -> !l.ajustes().isEmpty()).count();
    List<LinhaImportacao> pendencias =
        linhas.stream().filter(l -> !"INALTERADO".equals(l.status())).toList();
    String aviso = null;
    if (origem == null) {
      aviso = "Não há ciclo anterior: todos os itens foram tratados como novos.";
    } else if (semFotoAnterior > 0 && semFotoAnterior + criados >= linhas.size() / 2) {
      aviso =
          "Muitos itens estão sem foto no ciclo de origem ("
              + origem.getNome()
              + "). Se a comparação deveria ser com outro ciclo, informe cicloOrigemId.";
    }
    return new ImportacaoResponse(
        simular,
        destino.getId(),
        origem == null ? null : origem.getId(),
        origem == null ? null : origem.getNome(),
        aviso,
        linhas.size(),
        criados,
        atualizados,
        semFotoAnterior,
        inalterados,
        precisamFoto,
        erros,
        dadosAjustados,
        ajustesPorCampo,
        diferencasPorCampo,
        pendencias,
        ausentes);
  }

  private static int contar(List<LinhaImportacao> linhas, String status) {
    return (int) linhas.stream().filter(l -> status.equals(l.status())).count();
  }

  private record LinhaLida(int numero, Map<String, String> valores) {
    String get(String cabecalho) {
      return valores.getOrDefault(normalizarCabecalho(cabecalho), "");
    }
  }

  private static final class Contexto {
    final boolean simular;
    final Set<Ativo> encontrados = new HashSet<>();
    final Set<String> chavesNovas = new HashSet<>();
    int sequenciaSemIdentificador;

    Contexto(boolean simular) {
      this.simular = simular;
    }
  }

  // Índices dos ativos do ciclo anterior
  static final class Indices {
    private final Map<String, Ativo> porPatrimonio = new HashMap<>();
    private final Map<String, Ativo> porSerial = new HashMap<>();
    private final Map<String, Ativo> porImei = new HashMap<>();
    private final Map<String, Ativo> porNumeroSerie = new HashMap<>();

    static Indices de(List<Ativo> ativos) {
      Indices idx = new Indices();
      for (Ativo a : ativos) {
        if (a.getPatrimonio() != null && !a.getPatrimonio().isBlank()) {
          idx.porPatrimonio.putIfAbsent(chavePatrimonio(a.getPatrimonio()), a);
        }
        String serial = chaveTexto(a.getServiceTagSerial());
        if (serial != null) idx.porSerial.putIfAbsent(serial, a);
        String imei = chaveTexto(a.getImei1());
        if (imei != null) idx.porImei.putIfAbsent(imei, a);
        String numSerie = chaveTexto(a.getNumeroSerie());
        if (numSerie != null) idx.porNumeroSerie.putIfAbsent(numSerie, a);
      }
      return idx;
    }

    // Todos os ativos distintos que coincidem por qualquer um dos identificadores
    Set<Ativo> encontrar(
        String patChave, String serialChave, String imeiChave, String numSerieChave) {
      Set<Ativo> achados = new LinkedHashSet<>();
      if (patChave != null && porPatrimonio.get(patChave) != null) {
        achados.add(porPatrimonio.get(patChave));
      }
      if (serialChave != null && porSerial.get(serialChave) != null) {
        achados.add(porSerial.get(serialChave));
      }
      if (imeiChave != null && porImei.get(imeiChave) != null) {
        achados.add(porImei.get(imeiChave));
      }
      if (numSerieChave != null && porNumeroSerie.get(numSerieChave) != null) {
        achados.add(porNumeroSerie.get(numSerieChave));
      }
      return achados;
    }

    boolean temSerial(String serialChave) {
      return porSerial.containsKey(serialChave);
    }
  }
}
