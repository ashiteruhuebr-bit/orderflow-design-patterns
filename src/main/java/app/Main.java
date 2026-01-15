========================
PROJETO: OrderFlow (Java)
========================

PASTA RAIZ:
orderflow/
  src/
    main/
      java/
        app/
          Main.java
        domain/
          Item.java
          Order.java
          OrderState.java
          states/
            CancelledState.java
            CreatedState.java
            PaidState.java
            ShippedState.java
        notification/
          AuditLogService.java
          EmailService.java
          InventoryService.java
          Notifier.java
          OrderObserver.java
        payment/
          BoletoPayment.java
          CardPayment.java
          PaymentFactory.java
          PaymentResult.java
          PaymentStrategy.java
          PixPayment.java
        pricing/
          BasePrice.java
          CouponDiscount.java
          DiscountDecorator.java
          FreeShippingDiscount.java
          PriceComponent.java

------------------------------------------------
ARQUIVO: src/main/java/app/Main.java
------------------------------------------------
package app;

import domain.Item;
import domain.Order;
import notification.*;
import payment.*;
import pricing.*;

import java.math.BigDecimal;

public class Main {
    public static void main(String[] args) {
        // Observer (via Notifier singleton)
        Notifier notifier = Notifier.getInstance();
        notifier.subscribe(new EmailService());
        notifier.subscribe(new InventoryService());
        notifier.subscribe(new AuditLogService());

        // Builder: cria o pedido
        Order order = new Order.Builder()
                .customerEmail("cliente@email.com")
                .addItem(new Item("Mouse", new BigDecimal("120.00"), 1))
                .addItem(new Item("Teclado", new BigDecimal("200.00"), 1))
                .build();

        // Decorator: calcula total com descontos
        PriceComponent price = new BasePrice(order);
        price = new CouponDiscount(price, new BigDecimal("0.10"));        // -10%
        price = new FreeShippingDiscount(price, new BigDecimal("20.00")); // -20

        order.applyPricing(price);

        System.out.println("=======================================");
        System.out.println("Pricing: " + price.description());
        System.out.println("Total final: " + order.total());
        System.out.println("Status inicial: " + order.state());
        System.out.println("=======================================");

        // Factory + Strategy: escolhe pagamento
        PaymentStrategy payment = PaymentFactory.from("PIX");
        PaymentResult result = payment.pay(order);
        System.out.println("Pagamento: " + result.message());

        if (result.success()) {
            order.pay(); // State: CREATED -> PAID (e notifica)
        }

        System.out.println("Status após pagamento: " + order.state());

        order.ship(); // State: PAID -> SHIPPED (e notifica)
        System.out.println("Status após envio: " + order.state());

        System.out.println("=======================================");
        System.out.println("FIM");
    }
}

------------------------------------------------
ARQUIVO: src/main/java/domain/Item.java
------------------------------------------------
package domain;

import java.math.BigDecimal;

public record Item(String name, BigDecimal unitPrice, int quantity) {
    public BigDecimal total() {
        return unitPrice.multiply(BigDecimal.valueOf(quantity));
    }
}

------------------------------------------------
ARQUIVO: src/main/java/domain/OrderState.java
------------------------------------------------
package domain;

public interface OrderState {
    String name();
    void pay(Order order);
    void ship(Order order);
    void cancel(Order order);
}

------------------------------------------------
ARQUIVO: src/main/java/domain/Order.java
------------------------------------------------
package domain;

import domain.states.CreatedState;
import pricing.PriceComponent;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

public class Order {
    private final String customerEmail;
    private final List<Item> items;
    private BigDecimal total;
    private OrderState state;

    private Order(Builder b) {
        this.customerEmail = b.customerEmail;
        this.items = List.copyOf(b.items);
        this.total = BigDecimal.ZERO;
        this.state = new CreatedState();
    }

    public String customerEmail() { return customerEmail; }
    public List<Item> items() { return Collections.unmodifiableList(items); }
    public BigDecimal total() { return total; }
    public String state() { return state.name(); }

    public void setState(OrderState state) { this.state = state; }

    public void applyPricing(PriceComponent pricing) {
        this.total = pricing.value();
    }

    // delega transições para o State atual
    public void pay() { state.pay(this); }
    public void ship() { state.ship(this); }
    public void cancel() { state.cancel(this); }

    public static class Builder {
        private String customerEmail;
        private final List<Item> items = new ArrayList<>();

        public Builder customerEmail(String email) {
            this.customerEmail = email;
            return this;
        }

        public Builder addItem(Item item) {
            this.items.add(item);
            return this;
        }

        public Order build() {
            if (customerEmail == null || customerEmail.isBlank())
                throw new IllegalArgumentException("customerEmail obrigatório");
            if (items.isEmpty())
                throw new IllegalArgumentException("Pedido precisa de pelo menos 1 item");
            return new Order(this);
        }
    }
}

------------------------------------------------
ARQUIVO: src/main/java/domain/states/CreatedState.java
------------------------------------------------
package domain.states;

import domain.Order;
import domain.OrderState;
import notification.Notifier;

public class CreatedState implements OrderState {
    @Override public String name() { return "CREATED"; }

    @Override
    public void pay(Order order) {
        order.setState(new PaidState());
        Notifier.getInstance().notify("PAID", order);
    }

    @Override
    public void ship(Order order) {
        throw new IllegalStateException("Não pode enviar antes de pagar");
    }

    @Override
    public void cancel(Order order) {
        order.setState(new CancelledState());
        Notifier.getInstance().notify("CANCELLED", order);
    }
}

------------------------------------------------
ARQUIVO: src/main/java/domain/states/PaidState.java
------------------------------------------------
package domain.states;

import domain.Order;
import domain.OrderState;
import notification.Notifier;

public class PaidState implements OrderState {
    @Override public String name() { return "PAID"; }

    @Override
    public void pay(Order order) {
        throw new IllegalStateException("Pedido já está pago");
    }

    @Override
    public void ship(Order order) {
        order.setState(new ShippedState());
        Notifier.getInstance().notify("SHIPPED", order);
    }

    @Override
    public void cancel(Order order) {
        throw new IllegalStateException("Não pode cancelar após pagamento (simulação)");
    }
}

------------------------------------------------
ARQUIVO: src/main/java/domain/states/ShippedState.java
------------------------------------------------
package domain.states;

import domain.Order;
import domain.OrderState;

public class ShippedState implements OrderState {
    @Override public String name() { return "SHIPPED"; }

    @Override public void pay(Order order) { throw new IllegalStateException("Pedido já enviado"); }
    @Override public void ship(Order order) { throw new IllegalStateException("Pedido já enviado"); }
    @Override public void cancel(Order order) { throw new IllegalStateException("Não pode cancelar após envio"); }
}

------------------------------------------------
ARQUIVO: src/main/java/domain/states/CancelledState.java
------------------------------------------------
package domain.states;

import domain.Order;
import domain.OrderState;

public class CancelledState implements OrderState {
    @Override public String name() { return "CANCELLED"; }

    @Override public void pay(Order order) { throw new IllegalStateException("Pedido cancelado"); }
    @Override public void ship(Order order) { throw new IllegalStateException("Pedido cancelado"); }
    @Override public void cancel(Order order) { throw new IllegalStateException("Pedido já cancelado"); }
}

------------------------------------------------
ARQUIVO: src/main/java/notification/OrderObserver.java
------------------------------------------------
package notification;

import domain.Order;

public interface OrderObserver {
    void onOrderEvent(String event, Order order);
}

------------------------------------------------
ARQUIVO: src/main/java/notification/Notifier.java
------------------------------------------------
package notification;

import domain.Order;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

public class Notifier {
    private static final Notifier INSTANCE = new Notifier(); // Singleton
    private final List<OrderObserver> observers = new CopyOnWriteArrayList<>();

    private Notifier() {}

    public static Notifier getInstance() {
        return INSTANCE;
    }

    public void subscribe(OrderObserver observer) {
        observers.add(observer);
    }

    public void notify(String event, Order order) {
        for (OrderObserver o : observers) {
            o.onOrderEvent(event, order);
        }
    }
}

------------------------------------------------
ARQUIVO: src/main/java/notification/EmailService.java
------------------------------------------------
package notification;

import domain.Order;

public class EmailService implements OrderObserver {
    @Override
    public void onOrderEvent(String event, Order order) {
        System.out.println("[EMAIL] Evento=" + event + " | para=" + order.customerEmail());
    }
}

------------------------------------------------
ARQUIVO: src/main/java/notification/InventoryService.java
------------------------------------------------
package notification;

import domain.Order;

public class InventoryService implements OrderObserver {
    @Override
    public void onOrderEvent(String event, Order order) {
        if ("PAID".equals(event)) {
            System.out.println("[ESTOQUE] Baixando estoque de " + order.items().size() + " item(ns)");
        }
    }
}

------------------------------------------------
ARQUIVO: src/main/java/notification/AuditLogService.java
------------------------------------------------
package notification;

import domain.Order;

public class AuditLogService implements OrderObserver {
    @Override
    public void onOrderEvent(String event, Order order) {
        System.out.println("[AUDIT] Evento=" + event + " | total=" + order.total());
    }
}

------------------------------------------------
ARQUIVO: src/main/java/payment/PaymentStrategy.java
------------------------------------------------
package payment;

import domain.Order;

public interface PaymentStrategy {
    PaymentResult pay(Order order);
}

------------------------------------------------
ARQUIVO: src/main/java/payment/PaymentResult.java
------------------------------------------------
package payment;

public record PaymentResult(boolean success, String message) {}

------------------------------------------------
ARQUIVO: src/main/java/payment/PixPayment.java
------------------------------------------------
package payment;

import domain.Order;

public class PixPayment implements PaymentStrategy {
    @Override
    public PaymentResult pay(Order order) {
        return new PaymentResult(true, "PIX aprovado | total=" + order.total());
    }
}

------------------------------------------------
ARQUIVO: src/main/java/payment/CardPayment.java
------------------------------------------------
package payment;

import domain.Order;

public class CardPayment implements PaymentStrategy {
    @Override
    public PaymentResult pay(Order order) {
        return new PaymentResult(true, "Cartão aprovado | total=" + order.total());
    }
}

------------------------------------------------
ARQUIVO: src/main/java/payment/BoletoPayment.java
------------------------------------------------
package payment;

import domain.Order;

public class BoletoPayment implements PaymentStrategy {
    @Override
    public PaymentResult pay(Order order) {
        return new PaymentResult(true, "Boleto gerado | total=" + order.total());
    }
}

------------------------------------------------
ARQUIVO: src/main/java/payment/PaymentFactory.java
------------------------------------------------
package payment;

public class PaymentFactory {
    public static PaymentStrategy from(String method) {
        return switch (method.toUpperCase()) {
            case "PIX" -> new PixPayment();
            case "CARD" -> new CardPayment();
            case "BOLETO" -> new BoletoPayment();
            default -> throw new IllegalArgumentException("Método inválido: " + method);
        };
    }
}

------------------------------------------------
ARQUIVO: src/main/java/pricing/PriceComponent.java
------------------------------------------------
package pricing;

import java.math.BigDecimal;

public interface PriceComponent {
    BigDecimal value();
    String description();
}

------------------------------------------------
ARQUIVO: src/main/java/pricing/BasePrice.java
------------------------------------------------
package pricing;

import domain.Order;

import java.math.BigDecimal;

public class BasePrice implements PriceComponent {
    private final Order order;

    public BasePrice(Order order) {
        this.order = order;
    }

    @Override
    public BigDecimal value() {
        return order.items().stream()
                .map(i -> i.total())
                .reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    @Override
    public String description() {
        return "BaseTotal";
    }
}

------------------------------------------------
ARQUIVO: src/main/java/pricing/DiscountDecorator.java
------------------------------------------------
package pricing;

import java.math.BigDecimal;

public abstract class DiscountDecorator implements PriceComponent {
    protected final PriceComponent wrap;

    protected DiscountDecorator(PriceComponent wrap) {
        this.wrap = wrap;
    }

    @Override
    public BigDecimal value() {
        return wrap.value();
    }

    @Override
    public String description() {
        return wrap.description();
    }
}

------------------------------------------------
ARQUIVO: src/main/java/pricing/CouponDiscount.java
------------------------------------------------
package pricing;

import java.math.BigDecimal;

public class CouponDiscount extends DiscountDecorator {
    private final BigDecimal percent; // 0..1

    public CouponDiscount(PriceComponent wrap, BigDecimal percent) {
        super(wrap);
        if (percent.compareTo(BigDecimal.ZERO) < 0 || percent.compareTo(BigDecimal.ONE) > 0)
            throw new IllegalArgumentException("percent deve estar entre 0 e 1");
        this.percent = percent;
    }

    @Override
    public BigDecimal value() {
        BigDecimal base = wrap.value();
        return base.subtract(base.multiply(percent));
    }

    @Override
    public String description() {
        return wrap.description() + " + Cupom(" + percent.multiply(BigDecimal.valueOf(100)) + "%)";
    }
}

------------------------------------------------
ARQUIVO: src/main/java/pricing/FreeShippingDiscount.java
------------------------------------------------
package pricing;

import java.math.BigDecimal;

public class FreeShippingDiscount extends DiscountDecorator {
    private final BigDecimal shipping;

    public FreeShippingDiscount(PriceComponent wrap, BigDecimal shipping) {
        super(wrap);
        this.shipping = shipping;
    }

    @Override
    public BigDecimal value() {
        return wrap.value().subtract(shipping);
    }

    @Override
    public String description() {
        return wrap.description() + " + FreteGratis(-" + shipping + ")";
    }
