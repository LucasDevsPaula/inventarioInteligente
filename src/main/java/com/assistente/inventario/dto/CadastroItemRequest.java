package com.assistente.inventario.dto;

import com.assistente.inventario.model.enums.TipoEquipamento;
import org.springframework.web.multipart.MultipartFile;

import java.util.List;

public record CadastroItemRequest(
        String matricula,
        String setorAtivo,
        TipoEquipamento tipoEquipamento,
        List<MultipartFile> fotos
) {}
