-- Portket schema


--
-- Name: balances; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.balances (
    id bigint NOT NULL,
    user_id bigint NOT NULL,
    instrument_id bigint NOT NULL,
    quantity numeric(10,2) NOT NULL,
    average_price numeric(10,2) NOT NULL,
    created_at timestamp(6) with time zone DEFAULT now() NOT NULL,
    updated_at timestamp(6) with time zone DEFAULT now() NOT NULL
);


--
-- Name: balances_id_seq; Type: SEQUENCE; Schema: public; Owner: -
--

CREATE SEQUENCE public.balances_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;


--
-- Name: balances_id_seq; Type: SEQUENCE OWNED BY; Schema: public; Owner: -
--

ALTER SEQUENCE public.balances_id_seq OWNED BY public.balances.id;


--
-- Name: batch_job_execution; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.batch_job_execution (
    job_execution_id bigint NOT NULL,
    version bigint,
    job_instance_id bigint NOT NULL,
    create_time timestamp without time zone NOT NULL,
    start_time timestamp without time zone,
    end_time timestamp without time zone,
    status character varying(10),
    exit_code character varying(2500),
    exit_message character varying(2500),
    last_updated timestamp without time zone
);


--
-- Name: batch_job_execution_context; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.batch_job_execution_context (
    job_execution_id bigint NOT NULL,
    short_context character varying(2500) NOT NULL,
    serialized_context text
);


--
-- Name: batch_job_execution_params; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.batch_job_execution_params (
    job_execution_id bigint NOT NULL,
    parameter_name character varying(100) NOT NULL,
    parameter_type character varying(100) NOT NULL,
    parameter_value character varying(2500),
    identifying character(1) NOT NULL
);


--
-- Name: batch_job_execution_seq; Type: SEQUENCE; Schema: public; Owner: -
--

CREATE SEQUENCE public.batch_job_execution_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;


--
-- Name: batch_job_instance; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.batch_job_instance (
    job_instance_id bigint NOT NULL,
    version bigint,
    job_name character varying(100) NOT NULL,
    job_key character varying(32) NOT NULL
);


--
-- Name: batch_job_seq; Type: SEQUENCE; Schema: public; Owner: -
--

CREATE SEQUENCE public.batch_job_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;


--
-- Name: batch_step_execution; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.batch_step_execution (
    step_execution_id bigint NOT NULL,
    version bigint NOT NULL,
    step_name character varying(100) NOT NULL,
    job_execution_id bigint NOT NULL,
    create_time timestamp without time zone NOT NULL,
    start_time timestamp without time zone,
    end_time timestamp without time zone,
    status character varying(10),
    commit_count bigint,
    read_count bigint,
    filter_count bigint,
    write_count bigint,
    read_skip_count bigint,
    write_skip_count bigint,
    process_skip_count bigint,
    rollback_count bigint,
    exit_code character varying(2500),
    exit_message character varying(2500),
    last_updated timestamp without time zone
);


--
-- Name: batch_step_execution_context; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.batch_step_execution_context (
    step_execution_id bigint NOT NULL,
    short_context character varying(2500) NOT NULL,
    serialized_context text
);


--
-- Name: batch_step_execution_seq; Type: SEQUENCE; Schema: public; Owner: -
--

CREATE SEQUENCE public.batch_step_execution_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;


--
-- Name: calculation_logs; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.calculation_logs (
    id bigint NOT NULL,
    execution_date date NOT NULL,
    ticker character varying(10),
    total_stocks integer,
    success_count integer,
    error_count integer,
    start_time timestamp with time zone,
    end_time timestamp with time zone,
    duration_seconds integer,
    status character varying(20),
    error_message text,
    created_at timestamp with time zone DEFAULT now()
);


--
-- Name: calculation_logs_id_seq; Type: SEQUENCE; Schema: public; Owner: -
--

CREATE SEQUENCE public.calculation_logs_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;


--
-- Name: calculation_logs_id_seq; Type: SEQUENCE OWNED BY; Schema: public; Owner: -
--

ALTER SEQUENCE public.calculation_logs_id_seq OWNED BY public.calculation_logs.id;


--
-- Name: dividends; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.dividends (
    id bigint NOT NULL,
    user_id bigint NOT NULL,
    portfolio_id bigint,
    instrument_id bigint NOT NULL,
    pay_date date NOT NULL,
    ex_date date,
    record_date date,
    amount_per_share numeric(14,4) NOT NULL,
    currency character varying(3) NOT NULL,
    shares numeric(14,4) NOT NULL,
    total_amount numeric(14,2) NOT NULL,
    source character varying(20) DEFAULT 'USER'::character varying NOT NULL,
    memo character varying(255),
    created_at timestamp without time zone NOT NULL,
    updated_at timestamp without time zone NOT NULL
);


--
-- Name: dividends_id_seq; Type: SEQUENCE; Schema: public; Owner: -
--

CREATE SEQUENCE public.dividends_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;


--
-- Name: dividends_id_seq; Type: SEQUENCE OWNED BY; Schema: public; Owner: -
--

ALTER SEQUENCE public.dividends_id_seq OWNED BY public.dividends.id;


--
-- Name: exchange_rates; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.exchange_rates (
    id bigint NOT NULL,
    currency_pair character varying(10) NOT NULL,
    rate_date date NOT NULL,
    open numeric(10,4),
    high numeric(10,4),
    low numeric(10,4),
    close numeric(10,4),
    volume bigint,
    adj_close numeric(10,4),
    created_at timestamp(6) with time zone DEFAULT now() NOT NULL,
    updated_at timestamp(6) with time zone DEFAULT now() NOT NULL
);


--
-- Name: exchange_rates_id_seq; Type: SEQUENCE; Schema: public; Owner: -
--

CREATE SEQUENCE public.exchange_rates_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;


--
-- Name: exchange_rates_id_seq; Type: SEQUENCE OWNED BY; Schema: public; Owner: -
--

ALTER SEQUENCE public.exchange_rates_id_seq OWNED BY public.exchange_rates.id;


--
-- Name: financial_goals; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.financial_goals (
    id bigint NOT NULL,
    user_id bigint NOT NULL,
    portfolio_id bigint,
    name character varying(100) NOT NULL,
    target_amount numeric(18,2) NOT NULL,
    currency character varying(10) NOT NULL,
    deadline date NOT NULL,
    monthly_plan numeric(18,2),
    created_at timestamp without time zone NOT NULL,
    updated_at timestamp without time zone NOT NULL,
    CONSTRAINT financial_goals_target_amount_check CHECK ((target_amount > (0)::numeric))
);


--
-- Name: financial_goals_id_seq; Type: SEQUENCE; Schema: public; Owner: -
--

CREATE SEQUENCE public.financial_goals_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;


--
-- Name: financial_goals_id_seq; Type: SEQUENCE OWNED BY; Schema: public; Owner: -
--

ALTER SEQUENCE public.financial_goals_id_seq OWNED BY public.financial_goals.id;


--
-- Name: goals; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.goals (
    id bigint NOT NULL,
    user_id bigint NOT NULL,
    portfolio_id bigint,
    target_allocation jsonb NOT NULL,
    horizon_months integer NOT NULL,
    created_at timestamp without time zone NOT NULL,
    updated_at timestamp without time zone NOT NULL,
    CONSTRAINT goals_horizon_months_check CHECK ((horizon_months > 0))
);


--
-- Name: goals_id_seq; Type: SEQUENCE; Schema: public; Owner: -
--

CREATE SEQUENCE public.goals_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;


--
-- Name: goals_id_seq; Type: SEQUENCE OWNED BY; Schema: public; Owner: -
--

ALTER SEQUENCE public.goals_id_seq OWNED BY public.goals.id;


--
-- Name: holdings; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.holdings (
    id bigint NOT NULL,
    portfolio_id bigint NOT NULL,
    instrument_id bigint NOT NULL,
    quantity numeric(14,4) NOT NULL,
    average_price numeric(14,2) NOT NULL,
    weight numeric(5,2) DEFAULT 0.00,
    created_at timestamp(6) with time zone DEFAULT now() NOT NULL,
    updated_at timestamp(6) with time zone DEFAULT now() NOT NULL
);


--
-- Name: holdings_id_seq; Type: SEQUENCE; Schema: public; Owner: -
--

CREATE SEQUENCE public.holdings_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;


--
-- Name: holdings_id_seq; Type: SEQUENCE OWNED BY; Schema: public; Owner: -
--

ALTER SEQUENCE public.holdings_id_seq OWNED BY public.holdings.id;


--
-- Name: instrument_inbox; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.instrument_inbox (
    id bigint NOT NULL,
    source character varying(20) NOT NULL,
    biz_date date NOT NULL,
    ticker character varying(20) NOT NULL,
    name character varying(200) NOT NULL,
    currency character varying(3) NOT NULL,
    isin character varying(20),
    raw_json jsonb NOT NULL,
    received_at timestamp without time zone DEFAULT CURRENT_TIMESTAMP NOT NULL,
    merged_at timestamp without time zone
);


--
-- Name: instrument_inbox_id_seq; Type: SEQUENCE; Schema: public; Owner: -
--

CREATE SEQUENCE public.instrument_inbox_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;


--
-- Name: instrument_inbox_id_seq; Type: SEQUENCE OWNED BY; Schema: public; Owner: -
--

ALTER SEQUENCE public.instrument_inbox_id_seq OWNED BY public.instrument_inbox.id;


--
-- Name: instrument_tags; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.instrument_tags (
    id bigint NOT NULL,
    tag_id bigint NOT NULL,
    instrument_id bigint NOT NULL,
    created_at timestamp(6) with time zone DEFAULT now() NOT NULL,
    updated_at timestamp(6) with time zone DEFAULT now() NOT NULL
);


--
-- Name: instrument_tags_id_seq; Type: SEQUENCE; Schema: public; Owner: -
--

CREATE SEQUENCE public.instrument_tags_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;


--
-- Name: instrument_tags_id_seq; Type: SEQUENCE OWNED BY; Schema: public; Owner: -
--

ALTER SEQUENCE public.instrument_tags_id_seq OWNED BY public.instrument_tags.id;


--
-- Name: instruments; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.instruments (
    id bigint NOT NULL,
    name character varying(100) NOT NULL,
    ticker character varying(20) NOT NULL,
    country character varying(50) NOT NULL,
    market character varying(20) NOT NULL,
    currency character varying(3) NOT NULL,
    current_price numeric(10,2),
    created_at timestamp(6) with time zone DEFAULT now() NOT NULL,
    updated_at timestamp(6) with time zone DEFAULT now() NOT NULL,
    asset_class character varying(20) NOT NULL,
    sector character varying(30),
    region character varying(10)
);


--
-- Name: instruments_id_seq; Type: SEQUENCE; Schema: public; Owner: -
--

CREATE SEQUENCE public.instruments_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;


--
-- Name: instruments_id_seq; Type: SEQUENCE OWNED BY; Schema: public; Owner: -
--

ALTER SEQUENCE public.instruments_id_seq OWNED BY public.instruments.id;


--
-- Name: investor_profiles; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.investor_profiles (
    id bigint NOT NULL,
    user_id bigint NOT NULL,
    total_score integer NOT NULL,
    risk_level character varying(15) NOT NULL,
    answers jsonb NOT NULL,
    assessed_at timestamp without time zone NOT NULL,
    created_at timestamp without time zone NOT NULL,
    updated_at timestamp without time zone NOT NULL,
    CONSTRAINT investor_profiles_total_score_check CHECK (((total_score >= 5) AND (total_score <= 20)))
);


--
-- Name: investor_profiles_id_seq; Type: SEQUENCE; Schema: public; Owner: -
--

CREATE SEQUENCE public.investor_profiles_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;


--
-- Name: investor_profiles_id_seq; Type: SEQUENCE OWNED BY; Schema: public; Owner: -
--

ALTER SEQUENCE public.investor_profiles_id_seq OWNED BY public.investor_profiles.id;


--
-- Name: notifications; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.notifications (
    id bigint NOT NULL,
    user_id bigint NOT NULL,
    type character varying(30) NOT NULL,
    title character varying(200) NOT NULL,
    message text NOT NULL,
    payload jsonb,
    read_at timestamp without time zone,
    created_at timestamp without time zone NOT NULL,
    updated_at timestamp without time zone NOT NULL
);


--
-- Name: notifications_id_seq; Type: SEQUENCE; Schema: public; Owner: -
--

CREATE SEQUENCE public.notifications_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;


--
-- Name: notifications_id_seq; Type: SEQUENCE OWNED BY; Schema: public; Owner: -
--

ALTER SEQUENCE public.notifications_id_seq OWNED BY public.notifications.id;


--
-- Name: portfolio_instruments; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.portfolio_instruments (
    id bigint NOT NULL,
    portfolio_id bigint NOT NULL,
    instrument_id bigint NOT NULL,
    weight numeric(5,2) DEFAULT 0.00,
    created_at timestamp(6) with time zone DEFAULT now() NOT NULL,
    updated_at timestamp(6) with time zone DEFAULT now() NOT NULL
);


--
-- Name: portfolio_instruments_id_seq; Type: SEQUENCE; Schema: public; Owner: -
--

CREATE SEQUENCE public.portfolio_instruments_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;


--
-- Name: portfolio_instruments_id_seq; Type: SEQUENCE OWNED BY; Schema: public; Owner: -
--

ALTER SEQUENCE public.portfolio_instruments_id_seq OWNED BY public.portfolio_instruments.id;


--
-- Name: portfolio_tags; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.portfolio_tags (
    id bigint NOT NULL,
    portfolio_id bigint NOT NULL,
    tag_id bigint NOT NULL,
    weight numeric(5,2) DEFAULT 0.00,
    created_at timestamp(6) with time zone DEFAULT now() NOT NULL,
    updated_at timestamp(6) with time zone DEFAULT now() NOT NULL
);


--
-- Name: portfolio_tags_id_seq; Type: SEQUENCE; Schema: public; Owner: -
--

CREATE SEQUENCE public.portfolio_tags_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;


--
-- Name: portfolio_tags_id_seq; Type: SEQUENCE OWNED BY; Schema: public; Owner: -
--

ALTER SEQUENCE public.portfolio_tags_id_seq OWNED BY public.portfolio_tags.id;


--
-- Name: portfolios; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.portfolios (
    id bigint NOT NULL,
    user_id bigint NOT NULL,
    name character varying(100) NOT NULL,
    created_at timestamp(6) with time zone DEFAULT now() NOT NULL,
    updated_at timestamp(6) with time zone DEFAULT now() NOT NULL,
    emoji character varying(8),
    color character varying(32),
    risk_profile character varying(32),
    risk_score smallint,
    CONSTRAINT ck_portfolio_risk_profile CHECK (((risk_profile IS NULL) OR ((risk_profile)::text = ANY ((ARRAY['CONSERVATIVE'::character varying, 'MODERATELY_CONSERVATIVE'::character varying, 'GROWTH'::character varying, 'AGGRESSIVE'::character varying])::text[])))),
    CONSTRAINT ck_portfolio_risk_score CHECK (((risk_score IS NULL) OR ((risk_score >= 0) AND (risk_score <= 100))))
);


--
-- Name: portfolios_id_seq; Type: SEQUENCE; Schema: public; Owner: -
--

CREATE SEQUENCE public.portfolios_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;


--
-- Name: portfolios_id_seq; Type: SEQUENCE OWNED BY; Schema: public; Owner: -
--

ALTER SEQUENCE public.portfolios_id_seq OWNED BY public.portfolios.id;


--
-- Name: price_history; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.price_history (
    id bigint NOT NULL,
    instrument_id bigint NOT NULL,
    price_date date NOT NULL,
    close numeric(14,4) NOT NULL,
    open numeric(14,4),
    high numeric(14,4),
    low numeric(14,4),
    volume bigint,
    created_at timestamp without time zone NOT NULL,
    updated_at timestamp without time zone NOT NULL
);


--
-- Name: price_history_id_seq; Type: SEQUENCE; Schema: public; Owner: -
--

CREATE SEQUENCE public.price_history_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;


--
-- Name: price_history_id_seq; Type: SEQUENCE OWNED BY; Schema: public; Owner: -
--

ALTER SEQUENCE public.price_history_id_seq OWNED BY public.price_history.id;


--
-- Name: rebalance_policies; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.rebalance_policies (
    portfolio_id bigint NOT NULL,
    target_band numeric(5,2) DEFAULT 5.0 NOT NULL,
    drift_threshold numeric(5,2) DEFAULT 25.0 NOT NULL,
    created_at timestamp without time zone NOT NULL,
    updated_at timestamp without time zone NOT NULL,
    CONSTRAINT rebalance_policies_drift_threshold_check CHECK ((drift_threshold > (0)::numeric)),
    CONSTRAINT rebalance_policies_target_band_check CHECK ((target_band > (0)::numeric))
);


--
-- Name: rebalance_proposals; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.rebalance_proposals (
    id bigint NOT NULL,
    portfolio_id bigint NOT NULL,
    user_id bigint NOT NULL,
    total_investment_amount numeric(18,2) NOT NULL,
    total_cost numeric(18,2) NOT NULL,
    items jsonb NOT NULL,
    created_at timestamp without time zone NOT NULL,
    updated_at timestamp without time zone NOT NULL,
    applied_tau_abs numeric(5,2),
    applied_tau_rel numeric(5,2),
    overall_action character varying(16),
    breaches jsonb,
    asset_class_items jsonb,
    as_of timestamp with time zone,
    amount_currency character varying(3),
    targets_renormalized boolean,
    unpriced_instruments jsonb
);


--
-- Name: rebalance_proposals_id_seq; Type: SEQUENCE; Schema: public; Owner: -
--

CREATE SEQUENCE public.rebalance_proposals_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;


--
-- Name: rebalance_proposals_id_seq; Type: SEQUENCE OWNED BY; Schema: public; Owner: -
--

ALTER SEQUENCE public.rebalance_proposals_id_seq OWNED BY public.rebalance_proposals.id;


--
-- Name: reports; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.reports (
    id bigint NOT NULL,
    user_id bigint NOT NULL,
    portfolio_id bigint,
    report_type character varying(50) NOT NULL,
    data jsonb,
    created_at timestamp(6) with time zone DEFAULT now() NOT NULL,
    updated_at timestamp(6) with time zone DEFAULT now() NOT NULL
);


--
-- Name: reports_id_seq; Type: SEQUENCE; Schema: public; Owner: -
--

CREATE SEQUENCE public.reports_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;


--
-- Name: reports_id_seq; Type: SEQUENCE OWNED BY; Schema: public; Owner: -
--

ALTER SEQUENCE public.reports_id_seq OWNED BY public.reports.id;


--
-- Name: stock_prices; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.stock_prices (
    id bigint NOT NULL,
    ticker character varying(10) NOT NULL,
    trade_date date NOT NULL,
    open_price numeric(12,2) NOT NULL,
    high_price numeric(12,2) NOT NULL,
    low_price numeric(12,2) NOT NULL,
    close_price numeric(12,2) NOT NULL,
    volume bigint NOT NULL,
    adj_close numeric(12,2),
    created_at timestamp with time zone DEFAULT now(),
    updated_at timestamp with time zone DEFAULT now()
);


--
-- Name: stock_prices_id_seq; Type: SEQUENCE; Schema: public; Owner: -
--

CREATE SEQUENCE public.stock_prices_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;


--
-- Name: stock_prices_id_seq; Type: SEQUENCE OWNED BY; Schema: public; Owner: -
--

ALTER SEQUENCE public.stock_prices_id_seq OWNED BY public.stock_prices.id;


--
-- Name: tags; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.tags (
    id bigint NOT NULL,
    name character varying(100) NOT NULL,
    user_id bigint NOT NULL,
    created_at timestamp(6) with time zone DEFAULT now() NOT NULL,
    updated_at timestamp(6) with time zone DEFAULT now() NOT NULL,
    color character varying(32),
    note character varying(255)
);


--
-- Name: tags_id_seq; Type: SEQUENCE; Schema: public; Owner: -
--

CREATE SEQUENCE public.tags_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;


--
-- Name: tags_id_seq; Type: SEQUENCE OWNED BY; Schema: public; Owner: -
--

ALTER SEQUENCE public.tags_id_seq OWNED BY public.tags.id;


--
-- Name: transaction_ingestion_candidates; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.transaction_ingestion_candidates (
    id bigint NOT NULL,
    user_id bigint NOT NULL,
    source_type character varying(20) NOT NULL,
    source_channel character varying(20) DEFAULT 'MANUAL_PASTE'::character varying NOT NULL,
    source_timezone character varying(40) DEFAULT 'Asia/Seoul'::character varying NOT NULL,
    raw_content text NOT NULL,
    raw_hash character(64) NOT NULL,
    parser_version character varying(50) NOT NULL,
    ticker_or_name character varying(200),
    resolved_instrument_id bigint,
    transaction_type character varying(15),
    execution_label character varying(15),
    quantity numeric(14,4),
    unit_price_or_amount numeric(14,2),
    amount_kind character varying(20),
    fee_amount numeric(14,2) DEFAULT 0 NOT NULL,
    tax_amount numeric(14,2) DEFAULT 0 NOT NULL,
    transaction_currency character varying(3) DEFAULT 'KRW'::character varying NOT NULL,
    executed_at timestamp without time zone,
    confidence_score numeric(3,2) DEFAULT 0 NOT NULL,
    status character varying(15) DEFAULT 'PENDING'::character varying NOT NULL,
    rejection_reason character varying(30),
    merged_into_transaction_id bigint,
    instrument_inbox_id bigint,
    expires_at timestamp without time zone NOT NULL,
    extraction_warnings jsonb,
    version bigint DEFAULT 0 NOT NULL,
    created_at timestamp without time zone DEFAULT CURRENT_TIMESTAMP NOT NULL,
    updated_at timestamp without time zone DEFAULT CURRENT_TIMESTAMP NOT NULL,
    reviewed_at timestamp without time zone
);


--
-- Name: transaction_ingestion_candidates_id_seq; Type: SEQUENCE; Schema: public; Owner: -
--

CREATE SEQUENCE public.transaction_ingestion_candidates_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;


--
-- Name: transaction_ingestion_candidates_id_seq; Type: SEQUENCE OWNED BY; Schema: public; Owner: -
--

ALTER SEQUENCE public.transaction_ingestion_candidates_id_seq OWNED BY public.transaction_ingestion_candidates.id;


--
-- Name: transactions; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.transactions (
    id bigint NOT NULL,
    user_id bigint NOT NULL,
    instrument_id bigint NOT NULL,
    transaction_type character varying(15) NOT NULL,
    quantity numeric(14,4) NOT NULL,
    amount numeric(14,2) NOT NULL,
    transaction_date date NOT NULL,
    created_at timestamp(6) with time zone DEFAULT now() NOT NULL,
    updated_at timestamp(6) with time zone DEFAULT now() NOT NULL,
    portfolio_id bigint,
    avg_price_at_transaction numeric(14,2),
    fee_amount numeric(14,2) DEFAULT 0 NOT NULL,
    tax_amount numeric(14,2) DEFAULT 0 NOT NULL,
    transaction_currency character varying(3) DEFAULT 'KRW'::character varying NOT NULL
);


--
-- Name: transactions_id_seq; Type: SEQUENCE; Schema: public; Owner: -
--

CREATE SEQUENCE public.transactions_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;


--
-- Name: transactions_id_seq; Type: SEQUENCE OWNED BY; Schema: public; Owner: -
--

ALTER SEQUENCE public.transactions_id_seq OWNED BY public.transactions.id;


--
-- Name: users; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.users (
    id bigint NOT NULL,
    email character varying(255) NOT NULL,
    name character varying(255),
    created_at timestamp(6) with time zone DEFAULT now() NOT NULL,
    updated_at timestamp(6) with time zone DEFAULT now() NOT NULL,
    onboarded_at timestamp with time zone,
    provider character varying(32) NOT NULL,
    profile_picture character varying(512)
);


--
-- Name: users_id_seq; Type: SEQUENCE; Schema: public; Owner: -
--

CREATE SEQUENCE public.users_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;


--
-- Name: users_id_seq; Type: SEQUENCE OWNED BY; Schema: public; Owner: -
--

ALTER SEQUENCE public.users_id_seq OWNED BY public.users.id;


--
-- Name: balances id; Type: DEFAULT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.balances ALTER COLUMN id SET DEFAULT nextval('public.balances_id_seq'::regclass);


--
-- Name: calculation_logs id; Type: DEFAULT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.calculation_logs ALTER COLUMN id SET DEFAULT nextval('public.calculation_logs_id_seq'::regclass);


--
-- Name: dividends id; Type: DEFAULT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.dividends ALTER COLUMN id SET DEFAULT nextval('public.dividends_id_seq'::regclass);


--
-- Name: exchange_rates id; Type: DEFAULT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.exchange_rates ALTER COLUMN id SET DEFAULT nextval('public.exchange_rates_id_seq'::regclass);


--
-- Name: financial_goals id; Type: DEFAULT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.financial_goals ALTER COLUMN id SET DEFAULT nextval('public.financial_goals_id_seq'::regclass);


--
-- Name: goals id; Type: DEFAULT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.goals ALTER COLUMN id SET DEFAULT nextval('public.goals_id_seq'::regclass);


--
-- Name: holdings id; Type: DEFAULT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.holdings ALTER COLUMN id SET DEFAULT nextval('public.holdings_id_seq'::regclass);


--
-- Name: instrument_inbox id; Type: DEFAULT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.instrument_inbox ALTER COLUMN id SET DEFAULT nextval('public.instrument_inbox_id_seq'::regclass);


--
-- Name: instrument_tags id; Type: DEFAULT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.instrument_tags ALTER COLUMN id SET DEFAULT nextval('public.instrument_tags_id_seq'::regclass);


--
-- Name: instruments id; Type: DEFAULT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.instruments ALTER COLUMN id SET DEFAULT nextval('public.instruments_id_seq'::regclass);


--
-- Name: investor_profiles id; Type: DEFAULT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.investor_profiles ALTER COLUMN id SET DEFAULT nextval('public.investor_profiles_id_seq'::regclass);


--
-- Name: notifications id; Type: DEFAULT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.notifications ALTER COLUMN id SET DEFAULT nextval('public.notifications_id_seq'::regclass);


--
-- Name: portfolio_instruments id; Type: DEFAULT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.portfolio_instruments ALTER COLUMN id SET DEFAULT nextval('public.portfolio_instruments_id_seq'::regclass);


--
-- Name: portfolio_tags id; Type: DEFAULT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.portfolio_tags ALTER COLUMN id SET DEFAULT nextval('public.portfolio_tags_id_seq'::regclass);


--
-- Name: portfolios id; Type: DEFAULT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.portfolios ALTER COLUMN id SET DEFAULT nextval('public.portfolios_id_seq'::regclass);


--
-- Name: price_history id; Type: DEFAULT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.price_history ALTER COLUMN id SET DEFAULT nextval('public.price_history_id_seq'::regclass);


--
-- Name: rebalance_proposals id; Type: DEFAULT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.rebalance_proposals ALTER COLUMN id SET DEFAULT nextval('public.rebalance_proposals_id_seq'::regclass);


--
-- Name: reports id; Type: DEFAULT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.reports ALTER COLUMN id SET DEFAULT nextval('public.reports_id_seq'::regclass);


--
-- Name: stock_prices id; Type: DEFAULT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.stock_prices ALTER COLUMN id SET DEFAULT nextval('public.stock_prices_id_seq'::regclass);


--
-- Name: tags id; Type: DEFAULT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.tags ALTER COLUMN id SET DEFAULT nextval('public.tags_id_seq'::regclass);


--
-- Name: transaction_ingestion_candidates id; Type: DEFAULT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.transaction_ingestion_candidates ALTER COLUMN id SET DEFAULT nextval('public.transaction_ingestion_candidates_id_seq'::regclass);


--
-- Name: transactions id; Type: DEFAULT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.transactions ALTER COLUMN id SET DEFAULT nextval('public.transactions_id_seq'::regclass);


--
-- Name: users id; Type: DEFAULT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.users ALTER COLUMN id SET DEFAULT nextval('public.users_id_seq'::regclass);


--
-- Name: balances balances_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.balances
    ADD CONSTRAINT balances_pkey PRIMARY KEY (id);


--
-- Name: batch_job_execution_context batch_job_execution_context_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.batch_job_execution_context
    ADD CONSTRAINT batch_job_execution_context_pkey PRIMARY KEY (job_execution_id);


--
-- Name: batch_job_execution batch_job_execution_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.batch_job_execution
    ADD CONSTRAINT batch_job_execution_pkey PRIMARY KEY (job_execution_id);


--
-- Name: batch_job_instance batch_job_instance_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.batch_job_instance
    ADD CONSTRAINT batch_job_instance_pkey PRIMARY KEY (job_instance_id);


--
-- Name: batch_step_execution_context batch_step_execution_context_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.batch_step_execution_context
    ADD CONSTRAINT batch_step_execution_context_pkey PRIMARY KEY (step_execution_id);


--
-- Name: batch_step_execution batch_step_execution_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.batch_step_execution
    ADD CONSTRAINT batch_step_execution_pkey PRIMARY KEY (step_execution_id);


--
-- Name: calculation_logs calculation_logs_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.calculation_logs
    ADD CONSTRAINT calculation_logs_pkey PRIMARY KEY (id);


--
-- Name: dividends dividends_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.dividends
    ADD CONSTRAINT dividends_pkey PRIMARY KEY (id);


--
-- Name: exchange_rates exchange_rates_currency_date_key; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.exchange_rates
    ADD CONSTRAINT exchange_rates_currency_date_key UNIQUE (currency_pair, rate_date);


--
-- Name: exchange_rates exchange_rates_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.exchange_rates
    ADD CONSTRAINT exchange_rates_pkey PRIMARY KEY (id);


--
-- Name: financial_goals financial_goals_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.financial_goals
    ADD CONSTRAINT financial_goals_pkey PRIMARY KEY (id);


--
-- Name: goals goals_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.goals
    ADD CONSTRAINT goals_pkey PRIMARY KEY (id);


--
-- Name: goals goals_user_id_key; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.goals
    ADD CONSTRAINT goals_user_id_key UNIQUE (user_id);


--
-- Name: holdings holdings_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.holdings
    ADD CONSTRAINT holdings_pkey PRIMARY KEY (id);


--
-- Name: instrument_inbox instrument_inbox_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.instrument_inbox
    ADD CONSTRAINT instrument_inbox_pkey PRIMARY KEY (id);


--
-- Name: instrument_tags instrument_tags_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.instrument_tags
    ADD CONSTRAINT instrument_tags_pkey PRIMARY KEY (id);


--
-- Name: instrument_tags instrument_tags_tag_id_instrument_id_key; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.instrument_tags
    ADD CONSTRAINT instrument_tags_tag_id_instrument_id_key UNIQUE (tag_id, instrument_id);


--
-- Name: instruments instruments_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.instruments
    ADD CONSTRAINT instruments_pkey PRIMARY KEY (id);


--
-- Name: investor_profiles investor_profiles_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.investor_profiles
    ADD CONSTRAINT investor_profiles_pkey PRIMARY KEY (id);


--
-- Name: investor_profiles investor_profiles_user_id_key; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.investor_profiles
    ADD CONSTRAINT investor_profiles_user_id_key UNIQUE (user_id);


--
-- Name: batch_job_instance job_inst_un; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.batch_job_instance
    ADD CONSTRAINT job_inst_un UNIQUE (job_name, job_key);


--
-- Name: notifications notifications_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.notifications
    ADD CONSTRAINT notifications_pkey PRIMARY KEY (id);


--
-- Name: portfolio_instruments portfolio_instruments_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.portfolio_instruments
    ADD CONSTRAINT portfolio_instruments_pkey PRIMARY KEY (id);


--
-- Name: portfolio_tags portfolio_tags_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.portfolio_tags
    ADD CONSTRAINT portfolio_tags_pkey PRIMARY KEY (id);


--
-- Name: portfolios portfolios_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.portfolios
    ADD CONSTRAINT portfolios_pkey PRIMARY KEY (id);


--
-- Name: price_history price_history_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.price_history
    ADD CONSTRAINT price_history_pkey PRIMARY KEY (id);


--
-- Name: rebalance_policies rebalance_policies_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.rebalance_policies
    ADD CONSTRAINT rebalance_policies_pkey PRIMARY KEY (portfolio_id);


--
-- Name: rebalance_proposals rebalance_proposals_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.rebalance_proposals
    ADD CONSTRAINT rebalance_proposals_pkey PRIMARY KEY (id);


--
-- Name: reports reports_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.reports
    ADD CONSTRAINT reports_pkey PRIMARY KEY (id);


--
-- Name: stock_prices stock_prices_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.stock_prices
    ADD CONSTRAINT stock_prices_pkey PRIMARY KEY (id);


--
-- Name: stock_prices stock_prices_ticker_date_unique; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.stock_prices
    ADD CONSTRAINT stock_prices_ticker_date_unique UNIQUE (ticker, trade_date);


--
-- Name: tags tags_name_uk; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.tags
    ADD CONSTRAINT tags_name_uk UNIQUE (name);


--
-- Name: tags tags_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.tags
    ADD CONSTRAINT tags_pkey PRIMARY KEY (id);


--
-- Name: transaction_ingestion_candidates transaction_ingestion_candidates_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.transaction_ingestion_candidates
    ADD CONSTRAINT transaction_ingestion_candidates_pkey PRIMARY KEY (id);


--
-- Name: transactions transactions_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.transactions
    ADD CONSTRAINT transactions_pkey PRIMARY KEY (id);


--
-- Name: balances uk_balances_user_instrument; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.balances
    ADD CONSTRAINT uk_balances_user_instrument UNIQUE (user_id, instrument_id);


--
-- Name: dividends uk_dividends_user_inst_paydate_source; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.dividends
    ADD CONSTRAINT uk_dividends_user_inst_paydate_source UNIQUE (user_id, instrument_id, pay_date, source);


--
-- Name: holdings uk_holdings_portfolio_instrument; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.holdings
    ADD CONSTRAINT uk_holdings_portfolio_instrument UNIQUE (portfolio_id, instrument_id);


--
-- Name: instrument_inbox uk_instrument_inbox_source_date_ticker; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.instrument_inbox
    ADD CONSTRAINT uk_instrument_inbox_source_date_ticker UNIQUE (source, biz_date, ticker);


--
-- Name: instruments uk_instruments_market_ticker; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.instruments
    ADD CONSTRAINT uk_instruments_market_ticker UNIQUE (market, ticker);


--
-- Name: price_history uk_price_history_instrument_date; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.price_history
    ADD CONSTRAINT uk_price_history_instrument_date UNIQUE (instrument_id, price_date);


--
-- Name: transaction_ingestion_candidates uk_transaction_ingestion_candidate_user_hash; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.transaction_ingestion_candidates
    ADD CONSTRAINT uk_transaction_ingestion_candidate_user_hash UNIQUE (user_id, raw_hash);


--
-- Name: exchange_rates uq_exchange_rate_pair_date; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.exchange_rates
    ADD CONSTRAINT uq_exchange_rate_pair_date UNIQUE (currency_pair, rate_date);


--
-- Name: financial_goals uq_financial_goal_user_name; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.financial_goals
    ADD CONSTRAINT uq_financial_goal_user_name UNIQUE (user_id, name);


--
-- Name: portfolios uq_portfolio_user_name; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.portfolios
    ADD CONSTRAINT uq_portfolio_user_name UNIQUE (user_id, name);


--
-- Name: users users_email_key; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.users
    ADD CONSTRAINT users_email_key UNIQUE (email);


--
-- Name: users users_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.users
    ADD CONSTRAINT users_pkey PRIMARY KEY (id);


--
-- Name: balances_instrument_idx; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX balances_instrument_idx ON public.balances USING btree (instrument_id);


--
-- Name: balances_user_idx; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX balances_user_idx ON public.balances USING btree (user_id);


--
-- Name: idx_calculation_logs_execution_date; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_calculation_logs_execution_date ON public.calculation_logs USING btree (execution_date);


--
-- Name: idx_calculation_logs_status; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_calculation_logs_status ON public.calculation_logs USING btree (status);


--
-- Name: idx_dividends_instrument_paydate; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_dividends_instrument_paydate ON public.dividends USING btree (instrument_id, pay_date DESC);


--
-- Name: idx_dividends_user_paydate; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_dividends_user_paydate ON public.dividends USING btree (user_id, pay_date DESC);


--
-- Name: idx_financial_goals_user_deadline; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_financial_goals_user_deadline ON public.financial_goals USING btree (user_id, deadline);


--
-- Name: idx_goals_portfolio_id; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_goals_portfolio_id ON public.goals USING btree (portfolio_id);


--
-- Name: idx_goals_user_id; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_goals_user_id ON public.goals USING btree (user_id);


--
-- Name: idx_instrument_inbox_unmerged; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_instrument_inbox_unmerged ON public.instrument_inbox USING btree (id) WHERE (merged_at IS NULL);


--
-- Name: idx_instruments_asset_class; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_instruments_asset_class ON public.instruments USING btree (asset_class);


--
-- Name: idx_instruments_region; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_instruments_region ON public.instruments USING btree (region);


--
-- Name: idx_instruments_sector; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_instruments_sector ON public.instruments USING btree (sector);


--
-- Name: idx_investor_profiles_user_id; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_investor_profiles_user_id ON public.investor_profiles USING btree (user_id);


--
-- Name: idx_notifications_user_created; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_notifications_user_created ON public.notifications USING btree (user_id, created_at DESC);


--
-- Name: idx_notifications_user_unread; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_notifications_user_unread ON public.notifications USING btree (user_id) WHERE (read_at IS NULL);


--
-- Name: idx_price_history_instrument_date; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_price_history_instrument_date ON public.price_history USING btree (instrument_id, price_date DESC);


--
-- Name: idx_rebalance_proposals_portfolio_created; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_rebalance_proposals_portfolio_created ON public.rebalance_proposals USING btree (portfolio_id, created_at DESC);


--
-- Name: idx_rebalance_proposals_user; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_rebalance_proposals_user ON public.rebalance_proposals USING btree (user_id);


--
-- Name: idx_stock_prices_date; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_stock_prices_date ON public.stock_prices USING btree (trade_date);


--
-- Name: idx_stock_prices_ticker_date; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_stock_prices_ticker_date ON public.stock_prices USING btree (ticker, trade_date);


--
-- Name: idx_transaction_ingestion_candidates_expires; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_transaction_ingestion_candidates_expires ON public.transaction_ingestion_candidates USING btree (expires_at) WHERE ((status)::text = 'PENDING'::text);


--
-- Name: idx_transaction_ingestion_candidates_pending; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_transaction_ingestion_candidates_pending ON public.transaction_ingestion_candidates USING btree (user_id, created_at DESC) WHERE ((status)::text = 'PENDING'::text);


--
-- Name: idx_transaction_ingestion_candidates_user_status_created; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_transaction_ingestion_candidates_user_status_created ON public.transaction_ingestion_candidates USING btree (user_id, status, created_at DESC);


--
-- Name: idx_transactions_portfolio_id; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_transactions_portfolio_id ON public.transactions USING btree (portfolio_id);


--
-- Name: instruments_ticker_idx; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX instruments_ticker_idx ON public.instruments USING btree (ticker);


--
-- Name: portfolios_user_idx; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX portfolios_user_idx ON public.portfolios USING btree (user_id);


--
-- Name: reports_portfolio_idx; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX reports_portfolio_idx ON public.reports USING btree (portfolio_id);


--
-- Name: reports_user_idx; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX reports_user_idx ON public.reports USING btree (user_id);


--
-- Name: tags_name_idx; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX tags_name_idx ON public.tags USING btree (name);


--
-- Name: tags_user_name_ux; Type: INDEX; Schema: public; Owner: -
--

CREATE UNIQUE INDEX tags_user_name_ux ON public.tags USING btree (user_id, name);


--
-- Name: transactions_instrument_idx; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX transactions_instrument_idx ON public.transactions USING btree (instrument_id);


--
-- Name: transactions_user_idx; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX transactions_user_idx ON public.transactions USING btree (user_id);


--
-- Name: dividends dividends_instrument_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.dividends
    ADD CONSTRAINT dividends_instrument_id_fkey FOREIGN KEY (instrument_id) REFERENCES public.instruments(id);


--
-- Name: dividends dividends_portfolio_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.dividends
    ADD CONSTRAINT dividends_portfolio_id_fkey FOREIGN KEY (portfolio_id) REFERENCES public.portfolios(id);


--
-- Name: dividends dividends_user_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.dividends
    ADD CONSTRAINT dividends_user_id_fkey FOREIGN KEY (user_id) REFERENCES public.users(id);


--
-- Name: financial_goals financial_goals_portfolio_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.financial_goals
    ADD CONSTRAINT financial_goals_portfolio_id_fkey FOREIGN KEY (portfolio_id) REFERENCES public.portfolios(id);


--
-- Name: financial_goals financial_goals_user_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.financial_goals
    ADD CONSTRAINT financial_goals_user_id_fkey FOREIGN KEY (user_id) REFERENCES public.users(id);


--
-- Name: balances fk_balances_instrument; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.balances
    ADD CONSTRAINT fk_balances_instrument FOREIGN KEY (instrument_id) REFERENCES public.instruments(id);


--
-- Name: balances fk_balances_user; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.balances
    ADD CONSTRAINT fk_balances_user FOREIGN KEY (user_id) REFERENCES public.users(id);


--
-- Name: holdings fk_holdings_instrument; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.holdings
    ADD CONSTRAINT fk_holdings_instrument FOREIGN KEY (instrument_id) REFERENCES public.instruments(id);


--
-- Name: holdings fk_holdings_portfolio; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.holdings
    ADD CONSTRAINT fk_holdings_portfolio FOREIGN KEY (portfolio_id) REFERENCES public.portfolios(id);


--
-- Name: instrument_tags fk_instrument_tags_instrument; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.instrument_tags
    ADD CONSTRAINT fk_instrument_tags_instrument FOREIGN KEY (instrument_id) REFERENCES public.instruments(id);


--
-- Name: instrument_tags fk_instrument_tags_tag; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.instrument_tags
    ADD CONSTRAINT fk_instrument_tags_tag FOREIGN KEY (tag_id) REFERENCES public.tags(id);


--
-- Name: portfolio_instruments fk_portfolio_instruments_instrument; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.portfolio_instruments
    ADD CONSTRAINT fk_portfolio_instruments_instrument FOREIGN KEY (instrument_id) REFERENCES public.instruments(id);


--
-- Name: portfolio_instruments fk_portfolio_instruments_portfolio; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.portfolio_instruments
    ADD CONSTRAINT fk_portfolio_instruments_portfolio FOREIGN KEY (portfolio_id) REFERENCES public.portfolios(id);


--
-- Name: portfolio_tags fk_portfolio_tags_portfolio; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.portfolio_tags
    ADD CONSTRAINT fk_portfolio_tags_portfolio FOREIGN KEY (portfolio_id) REFERENCES public.portfolios(id);


--
-- Name: portfolio_tags fk_portfolio_tags_tag; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.portfolio_tags
    ADD CONSTRAINT fk_portfolio_tags_tag FOREIGN KEY (tag_id) REFERENCES public.tags(id);


--
-- Name: portfolios fk_portfolios_user; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.portfolios
    ADD CONSTRAINT fk_portfolios_user FOREIGN KEY (user_id) REFERENCES public.users(id);


--
-- Name: reports fk_reports_portfolio; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.reports
    ADD CONSTRAINT fk_reports_portfolio FOREIGN KEY (portfolio_id) REFERENCES public.portfolios(id) ON UPDATE CASCADE ON DELETE CASCADE;


--
-- Name: reports fk_reports_user; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.reports
    ADD CONSTRAINT fk_reports_user FOREIGN KEY (user_id) REFERENCES public.users(id) ON UPDATE CASCADE ON DELETE CASCADE;


--
-- Name: tags fk_tags_user; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.tags
    ADD CONSTRAINT fk_tags_user FOREIGN KEY (user_id) REFERENCES public.users(id);


--
-- Name: transactions fk_transactions_instrument; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.transactions
    ADD CONSTRAINT fk_transactions_instrument FOREIGN KEY (instrument_id) REFERENCES public.instruments(id);


--
-- Name: transactions fk_transactions_user; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.transactions
    ADD CONSTRAINT fk_transactions_user FOREIGN KEY (user_id) REFERENCES public.users(id);


--
-- Name: goals goals_portfolio_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.goals
    ADD CONSTRAINT goals_portfolio_id_fkey FOREIGN KEY (portfolio_id) REFERENCES public.portfolios(id);


--
-- Name: goals goals_user_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.goals
    ADD CONSTRAINT goals_user_id_fkey FOREIGN KEY (user_id) REFERENCES public.users(id);


--
-- Name: investor_profiles investor_profiles_user_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.investor_profiles
    ADD CONSTRAINT investor_profiles_user_id_fkey FOREIGN KEY (user_id) REFERENCES public.users(id);


--
-- Name: batch_job_execution_context job_exec_ctx_fk; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.batch_job_execution_context
    ADD CONSTRAINT job_exec_ctx_fk FOREIGN KEY (job_execution_id) REFERENCES public.batch_job_execution(job_execution_id);


--
-- Name: batch_job_execution_params job_exec_params_fk; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.batch_job_execution_params
    ADD CONSTRAINT job_exec_params_fk FOREIGN KEY (job_execution_id) REFERENCES public.batch_job_execution(job_execution_id);


--
-- Name: batch_step_execution job_exec_step_fk; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.batch_step_execution
    ADD CONSTRAINT job_exec_step_fk FOREIGN KEY (job_execution_id) REFERENCES public.batch_job_execution(job_execution_id);


--
-- Name: batch_job_execution job_inst_exec_fk; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.batch_job_execution
    ADD CONSTRAINT job_inst_exec_fk FOREIGN KEY (job_instance_id) REFERENCES public.batch_job_instance(job_instance_id);


--
-- Name: notifications notifications_user_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.notifications
    ADD CONSTRAINT notifications_user_id_fkey FOREIGN KEY (user_id) REFERENCES public.users(id);


--
-- Name: price_history price_history_instrument_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.price_history
    ADD CONSTRAINT price_history_instrument_id_fkey FOREIGN KEY (instrument_id) REFERENCES public.instruments(id);


--
-- Name: rebalance_policies rebalance_policies_portfolio_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.rebalance_policies
    ADD CONSTRAINT rebalance_policies_portfolio_id_fkey FOREIGN KEY (portfolio_id) REFERENCES public.portfolios(id) ON DELETE CASCADE;


--
-- Name: rebalance_proposals rebalance_proposals_portfolio_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.rebalance_proposals
    ADD CONSTRAINT rebalance_proposals_portfolio_id_fkey FOREIGN KEY (portfolio_id) REFERENCES public.portfolios(id) ON DELETE CASCADE;


--
-- Name: rebalance_proposals rebalance_proposals_user_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.rebalance_proposals
    ADD CONSTRAINT rebalance_proposals_user_id_fkey FOREIGN KEY (user_id) REFERENCES public.users(id);


--
-- Name: batch_step_execution_context step_exec_ctx_fk; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.batch_step_execution_context
    ADD CONSTRAINT step_exec_ctx_fk FOREIGN KEY (step_execution_id) REFERENCES public.batch_step_execution(step_execution_id);


--
-- Name: transaction_ingestion_candidates transaction_ingestion_candidate_merged_into_transaction_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.transaction_ingestion_candidates
    ADD CONSTRAINT transaction_ingestion_candidate_merged_into_transaction_id_fkey FOREIGN KEY (merged_into_transaction_id) REFERENCES public.transactions(id);


--
-- Name: transaction_ingestion_candidates transaction_ingestion_candidates_instrument_inbox_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.transaction_ingestion_candidates
    ADD CONSTRAINT transaction_ingestion_candidates_instrument_inbox_id_fkey FOREIGN KEY (instrument_inbox_id) REFERENCES public.instrument_inbox(id);


--
-- Name: transaction_ingestion_candidates transaction_ingestion_candidates_resolved_instrument_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.transaction_ingestion_candidates
    ADD CONSTRAINT transaction_ingestion_candidates_resolved_instrument_id_fkey FOREIGN KEY (resolved_instrument_id) REFERENCES public.instruments(id);


--
-- Name: transaction_ingestion_candidates transaction_ingestion_candidates_user_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.transaction_ingestion_candidates
    ADD CONSTRAINT transaction_ingestion_candidates_user_id_fkey FOREIGN KEY (user_id) REFERENCES public.users(id);


--
-- Name: transactions transactions_portfolio_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.transactions
    ADD CONSTRAINT transactions_portfolio_id_fkey FOREIGN KEY (portfolio_id) REFERENCES public.portfolios(id);


--
-- PostgreSQL database dump complete
--

