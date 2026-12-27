"""Расчёт энергопотребления протоколов установления ключа."""

from math import log

# Параметры смартфона Blackview BV6600E, полученные калибровкой
E_M = 0.358  # энергия умножения в поле, мкДж
KAPPA = dict(  # относительное энергопотребление операций
    M=1, A=0.137, I=265, AES=9.61, KS=168, C=0.398, RAND=9.63
)
V_DH = dict(DH25519=15889, DHP256=22023)  # объём одной стороны
H_0, H_MSG, H_KEY = 2.85, 2.68, 77  # затраты программы, умножения
E_MSG = {1: 258, 2: 217, 4: 185, 8: 148, 16: 138}  # энергия сообщения, мкДж
Q_MSG = 0.35  # отношение энергии сообщений без ожидания и после него
E_TX, E_RX = 0.024, 0.0043  # энергия передачи и приёма бита, мкДж
P_WAIT = 3.3  # мощность ожидания, мВт (мкДж/мс)
GAMMA_V = 2.06  # только для ведущего в парных протоколах


def interpolate(u):
    """Энергия сообщения при обмене с u партнёрами."""
    keys = sorted(E_MSG)
    for a, b in zip(keys, keys[1:]):
        if a <= u <= b:
            return E_MSG[a] + (E_MSG[b] - E_MSG[a]) * log(u / a) / log(b / a)
    raise ValueError("значение u вне диапазона калибровки")


def messages(proto, role, n):
    """Количество сообщений, переданные и принятые биты узла."""
    m = n if role == "Z" else 1
    if proto == "GROUP" and role == "Z":
        return 4 * n + 1, 384 * n + 256, 512 * n**2 + 128 * n
    if proto == "GROUP":
        return (
            6 * n - 1,
            512 * n**2 + 256 * n - 128,
            512 * n**2 - 256 * n + 384,
        )
    bits = dict(DH25519=864, DHP256=1120).get(proto, 576)
    return 2 * m, bits * m, bits * m


def volume(proto, role, n):
    """Вычислительный объём узла в умножениях поля."""
    m = n if role == "Z" else 1
    if proto in V_DH:
        return m * V_DH[proto]
    n_msg = messages(proto, role, n)[0]
    if proto == "GROUP":
        extra = H_0 + H_MSG * n_msg + H_KEY * m
        if role == "Z":
            ops = dict(M=2 * n**2 + 2 * n, A=3 * n**2 + n + 1, AES=2 * n)
            ops.update(KS=n, C=2 * n**2 + 3 * n + 2, RAND=n + 1)
        else:
            ops = dict(M=2 * n**3 + n, A=2 * n**3 + 2 * n**2 + n - 1, AES=2)
            ops.update(KS=1, C=6 * n**2 - 1, RAND=2 * n**2)
    else:  # парный протокол и парный протокол с обращением
        extra = H_0 * m + H_MSG * n_msg
        ops = dict(M=4 * m, A=6 * m, C=7 * m, RAND=2 * m)
        if proto == "PAIR_INV":
            ops.update(M=5 * m, A=7 * m, I=m)
    return sum(count * KAPPA[op] for op, count in ops.items()) + extra


def energy(proto, role, n, waits, t_wait, gamma_c):
    """Энергопотребление узла, мкДж. waits – количество ожиданий,
    t_wait – время ожидания в мс за одно выполнение протокола."""
    n_msg, tx, rx = messages(proto, role, n)
    partners = n if role == "Z" else 1
    phi = lambda a, m: (max(a, 1) + Q_MSG * (m - max(a, 1))) / m
    phi_pair = phi(1, 2 * partners)
    radio = phi(waits, n_msg) / phi_pair * interpolate(partners) * n_msg
    radio += E_TX * tx + E_RX * rx
    leader_pair = role == "Z" and proto in ("PAIR", "PAIR_INV")
    gamma_v = GAMMA_V if leader_pair else 1
    compute = gamma_v * E_M * volume(proto, role, n)
    return compute + P_WAIT * t_wait + gamma_c * radio


def network(proto, n, z, y, gamma_c):
    """Энергопотребление сети, мкДж. z, y – пары (waits, t_wait)."""
    e_z = energy(proto, "Z", n, *z, gamma_c)
    return e_z + n * energy(proto, "Y", n, *y, gamma_c)


def threshold(dh):
    """Пороговое количество узлов группы без учёта связи."""
    n = 1
    while True:
        v = volume("GROUP", "Z", n) + n * volume("GROUP", "Y", n)
        if v > 2 * n * V_DH[dh]:
            return n
        n += 1


if __name__ == "__main__":
    # количество и время ожиданий, измеренные на стендах при n = 5
    WAITS = dict(
        PAIR=((0.0, 0.4), (1.0, 21.8)),
        PAIR_INV=((0.1, 0.5), (1.0, 22.4)),
        GROUP=((2.5, 52.0), (9.0, 74.1)),
        DH25519=((5.0, 223.3), (1.0, 320.0)),
        DHP256=((5.0, 212.7), (1.0, 315.7)),
    )
    for name, (z, y) in WAITS.items():
        print(name, round(network(name, 5, z, y, 1.16) / 1000, 1), "мДж")
    print("пороги:", threshold("DH25519"), threshold("DHP256"))
