package com.chakchak.dto;

import java.util.List;

public record Archive(List<Folder> folders, long laterCount) {
}
