package com.cinema.model;

public record SnackOrderItem(int productId, String productName, int quantity, double unitPrice, double lineTotal) { }
